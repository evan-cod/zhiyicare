"""回调 Java。

作业执行完成后由 AI 服务主动 POST /internal/v1/ai/report-events。
eventId 由 jobId + 结果版本派生，重复发送不会产生重复处理。
发送失败记录到 callback_deliveries 并带退避重试。
"""

from __future__ import annotations

import hashlib
import logging
from datetime import datetime, timedelta, timezone

from zhiyi_ai.application.dependencies import Container

logger = logging.getLogger(__name__)


def _event_id(job_id: str, result_version: int) -> str:
    raw = f"{job_id}:{result_version}"
    return hashlib.sha256(raw.encode()).hexdigest()[:32]


async def send_report_event(container: Container, job: dict, status: str, summary: str,
                            abnormal_items: list, needs_input: list, result_version: int) -> bool:
    job_id = job["jobId"]
    event_id = _event_id(job_id, result_version)
    payload = {
        "eventId": event_id,
        "reportId": job["businessId"],
        "jobId": job_id,
        "inputRevision": job["inputRevision"],
        "attempt": job["attempt"],
        "resultVersion": result_version,
        "status": status,
        "summary": summary,
        "abnormalItems": abnormal_items or [],
        "needsInput": needs_input or [],
        "resultDigest": hashlib.sha256(
            (summary + str(abnormal_items)).encode()).hexdigest(),
    }
    now = datetime.now(timezone.utc)
    await container.mongo.callback_deliveries.update_one(
        {"eventId": event_id},
        {"$setOnInsert": {"jobId": job_id, "payload": payload, "attemptCount": 0,
                          "status": "PENDING", "nextRetryAt": now, "createdAt": now}},
        upsert=True,
    )
    return await deliver(container, event_id, payload)


async def deliver(container: Container, event_id: str, payload: dict) -> bool:
    logger.info("发送回调 event=%s report=%s status=%s", event_id, payload["reportId"], payload["status"])
    try:
        await container.java.post("/internal/v1/ai/report-events", payload)
        await container.mongo.callback_deliveries.update_one(
            {"eventId": event_id},
            {"$set": {"status": "DELIVERED", "deliveredAt": datetime.now(timezone.utc)}})
        return True
    except Exception as exc:
        row = await container.mongo.callback_deliveries.find_one({"eventId": event_id})
        count = int((row or {}).get("attemptCount", 0)) + 1
        await container.mongo.callback_deliveries.update_one(
            {"eventId": event_id},
            {"$set": {"status": "RETRY_WAIT" if count < 8 else "EXHAUSTED",
                      "attemptCount": count,
                      "lastError": str(exc)[:400],
                      "nextRetryAt": datetime.now(timezone.utc) + timedelta(seconds=min(300, 5 * 2 ** count))}})
        logger.warning("回调 Java 失败 event=%s: %s", event_id, exc)
        return False


async def retry_pending(container: Container) -> int:
    now = datetime.now(timezone.utc)
    cursor = container.mongo.callback_deliveries.find({
        "status": {"$in": ["PENDING", "RETRY_WAIT"]},
        "nextRetryAt": {"$lte": now},
    }).limit(10)
    sent = 0
    for row in await cursor.to_list(length=10):
        if await deliver(container, row["eventId"], row["payload"]):
            sent += 1
    return sent
