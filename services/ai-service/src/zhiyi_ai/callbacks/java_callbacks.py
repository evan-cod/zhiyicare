"""Java 报告回调：独立 delivery 状态机、租约领取、有界退避与永久失败隔离。

分析终态由 report_jobs 先行 CAS；本模块的任何失败都不会把分析状态改成 FAILED。
"""

from __future__ import annotations

import hashlib
import json
import logging
import re
import uuid
from datetime import datetime, timedelta, timezone
from typing import Any

from pymongo import ReturnDocument

from zhiyi_ai.application.dependencies import Container

logger = logging.getLogger(__name__)


def _now(container: Container) -> datetime:
    clock = getattr(container, "clock", None)
    return clock() if clock is not None else datetime.now(timezone.utc)


def report_event_id(job_id: str, result_version: int, status: str) -> str:
    """状态参与事件坐标，FAILED 与 SUCCEEDED 绝不共用同一 eventId。"""
    raw = f"{job_id}:{result_version}:{status}"
    return hashlib.sha256(raw.encode()).hexdigest()[:32]


def report_result_digest(result: dict[str, Any]) -> str:
    canonical = json.dumps(result or {}, ensure_ascii=False, sort_keys=True,
                           separators=(",", ":"), default=str)
    return hashlib.sha256(canonical.encode()).hexdigest()


def _retry_delay(container: Container, attempt_count: int) -> float:
    base = container.settings.callback_retry_base_seconds
    maximum = container.settings.callback_retry_max_seconds
    return min(maximum, base * (2 ** max(0, attempt_count - 1)))


def _lease_seconds(container: Container) -> float:
    return max(60.0, container.settings.java_timeout_seconds * 2)


def _recoverable(now: datetime) -> list[dict]:
    return [
        {"status": {"$in": ["PENDING", "RETRY_WAIT"]},
         "$or": [{"nextRetryAt": {"$lte": now}},
                 {"nextRetryAt": {"$exists": False}}, {"nextRetryAt": None}]},
        {"status": "SENDING", "$or": [{"leaseExpiresAt": {"$lte": now}},
                                      {"leaseExpiresAt": {"$exists": False}},
                                      {"leaseExpiresAt": None}]},
    ]


async def send_report_event(container: Container, job: dict, *, status: str,
                            result_version: int, result: dict) -> bool:
    job_id = job["jobId"]
    event_id = report_event_id(job_id, result_version, status)
    # 兼容旧结果中的空字段，摘要仍包含所有扩展字段。
    details = {
        "warnings": result.get("warnings") or [],
        "sourceReferences": result.get("sourceReferences") or [],
        "modelMetadata": result.get("modelMetadata") or {},
    }
    payload = {
        "eventId": event_id,
        "reportId": job["businessId"],
        "jobId": job_id,
        "inputRevision": job["inputRevision"],
        "attempt": job["attempt"],
        "resultVersion": result_version,
        "status": status,
        "summary": str(result.get("summary") or ""),
        "abnormalItems": result.get("abnormalItems") or [],
        "needsInput": result.get("needsInput") or [],
        **details,
        "resultDigest": report_result_digest({**result, **details}),
    }
    if not await _ensure_delivery(container, event_id, job_id, payload):
        return False
    return await _deliver_claimed(container, event_id)


async def _ensure_delivery(container: Container, event_id: str, job_id: str, payload: dict) -> bool:
    now = _now(container)
    await container.mongo.callback_deliveries.update_one(
        {"eventId": event_id},
        {"$setOnInsert": {"jobId": job_id, "payload": payload, "attemptCount": 0,
                          "status": "PENDING", "nextRetryAt": now, "createdAt": now}},
        upsert=True,
    )
    row = await container.mongo.callback_deliveries.find_one({"eventId": event_id})
    if not row:
        return False
    if row.get("payload") != payload:
        # 同一事件坐标不得被不同内容覆盖；保留明确的人工排查状态。
        logger.error("回调事件负载冲突 event=%s", event_id)
        await container.mongo.callback_deliveries.update_one(
            {"eventId": event_id, "status": {"$ne": "DELIVERED"}},
            {"$set": {"status": "EXHAUSTED", "lastError": "同一 eventId 的负载不一致",
                      "updatedAt": now},
             "$unset": {"leaseOwner": "", "leaseExpiresAt": "", "nextRetryAt": ""}},
        )
        return False
    return True


async def _claim(container: Container, event_id: str) -> dict | None:
    now = _now(container)
    owner = f"callback:{uuid.uuid4().hex}"
    return await container.mongo.callback_deliveries.find_one_and_update(
        {"eventId": event_id,
         "$and": [
             {"$or": _recoverable(now)},
             {"$or": [{"attemptCount": {"$lt": container.settings.callback_max_attempts}},
                       {"attemptCount": {"$exists": False}}]},
         ]},
        {"$set": {"status": "SENDING", "leaseOwner": owner,
                  "leaseExpiresAt": now + timedelta(seconds=_lease_seconds(container)),
                  "updatedAt": now},
         "$inc": {"attemptCount": 1}},
        return_document=ReturnDocument.AFTER,
    )


async def _deliver_claimed(container: Container, event_id: str) -> bool:
    row = await _claim(container, event_id)
    if not row:
        current = await container.mongo.callback_deliveries.find_one({"eventId": event_id})
        return bool(current and current.get("status") == "DELIVERED")
    owner = row["leaseOwner"]
    payload = row["payload"]
    logger.info("发送回调 event=%s report=%s status=%s", event_id, payload["reportId"], payload["status"])
    try:
        await container.java.post("/internal/v1/ai/report-events", payload)
    except Exception as exc:
        return await _finish_failure(container, row, owner, exc)
    result = await container.mongo.callback_deliveries.update_one(
        {"eventId": event_id, "status": "SENDING", "leaseOwner": owner},
        {"$set": {"status": "DELIVERED", "deliveredAt": _now(container), "updatedAt": _now(container),
                  "lastError": None},
         "$unset": {"leaseOwner": "", "leaseExpiresAt": "", "nextRetryAt": ""}},
    )
    # 返回 0 表示旧 owner 迟到；不能覆盖新 owner 的状态。
    return result.modified_count == 1


async def _finish_failure(container: Container, row: dict, owner: str, exc: Exception) -> bool:
    event_id = row["eventId"]
    count = int(row.get("attemptCount", 1))
    code = _http_status(exc)
    permanent = code is not None and 400 <= code < 500 and code != 429
    exhausted = permanent or count >= container.settings.callback_max_attempts
    now = _now(container)
    update = {
        "status": "EXHAUSTED" if exhausted else "RETRY_WAIT",
        "lastError": str(exc)[:400],
        "updatedAt": now,
    }
    unset = {"leaseOwner": "", "leaseExpiresAt": ""}
    if exhausted:
        unset["nextRetryAt"] = ""
    else:
        update["nextRetryAt"] = now + timedelta(seconds=_retry_delay(container, count))
    await container.mongo.callback_deliveries.update_one(
        {"eventId": event_id, "status": "SENDING", "leaseOwner": owner},
        {"$set": update, "$unset": unset},
    )
    logger.warning("回调 Java 失败 event=%s status=%s http=%s: %s",
                   event_id, update["status"], code, exc)
    return False


def _http_status(exc: Exception) -> int | None:
    direct = getattr(exc, "status_code", None)
    response = getattr(exc, "response", None)
    candidate = direct if direct is not None else getattr(response, "status_code", None)
    if candidate is not None:
        try:
            return int(candidate)
        except (TypeError, ValueError):
            pass
    match = re.search(r"\bJava\s+(\d{3})\b", str(exc))
    return int(match.group(1)) if match else None


async def retry_pending(container: Container) -> int:
    """单轮恢复入口，供 lifespan 监督器直接调用；不会永久阻塞或递归调度自身。"""
    now = _now(container)
    batch = min(100, container.settings.recovery_batch_size)
    cursor = container.mongo.callback_deliveries.find({"$or": _recoverable(now)}).limit(batch)
    sent = 0
    for row in await cursor.to_list(length=batch):
        try:
            # 崩溃发生在最后一次 SENDING 时，没有失败回调可推进计数；租约到期后明确耗尽。
            if (row.get("status") == "SENDING"
                    and int(row.get("attemptCount", 0)) >= container.settings.callback_max_attempts):
                await container.mongo.callback_deliveries.update_one(
                    {"eventId": row["eventId"], "status": "SENDING",
                     "leaseOwner": row.get("leaseOwner")},
                    {"$set": {"status": "EXHAUSTED", "lastError": "回调投递在最后一次执行中中断",
                              "updatedAt": _now(container)},
                     "$unset": {"leaseOwner": "", "leaseExpiresAt": "", "nextRetryAt": ""}},
                )
                continue
            if await _deliver_claimed(container, row["eventId"]):
                sent += 1
        except Exception as exc:
            logger.warning("回调恢复暂时失败 event=%s exception=%s", row.get("eventId"), type(exc).__name__)
    return sent
