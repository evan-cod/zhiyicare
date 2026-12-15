"""可恢复的报告作业执行器。

BackgroundTasks 与 lifespan 恢复器共用本类：同一原子 claim、fencing、heartbeat、
终态 CAS 和幂等结果/回调投影，不存在两套各自改写状态的执行路径。
"""

from __future__ import annotations

import asyncio
import copy
import hashlib
import json
import logging
import uuid
from contextlib import suppress
from datetime import datetime, timedelta, timezone
from typing import Any, Awaitable, Callable

from pymongo import ReturnDocument
from pymongo.errors import DuplicateKeyError

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.callbacks.java_callbacks import (
    report_event_id,
    report_result_digest,
    send_report_event,
)
from zhiyi_ai.graphs.report.analyze import analyze_context
from zhiyi_ai.infrastructure.http.java_client import JavaRejected, JavaUnavailable
from zhiyi_ai.infrastructure.llm.chat_client import LlmUnavailable
from zhiyi_ai.parsers.ocr import OcrWorkerError

logger = logging.getLogger(__name__)
TERMINAL = {"SUCCEEDED", "FAILED", "NEEDS_INPUT", "CANCELLED"}
ACTIVE = {"QUEUED", "RETRY_WAIT", "RUNNING"}
ContextAnalyzer = Callable[[Container, str], Awaitable[dict]]


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class JobRequestConflict(ValueError):
    """相同幂等键对应不同不可变输入，或终态不再接受取消。"""


class ReportJobService:

    def __init__(self, container: Container, *, clock: Callable[[], datetime] = utcnow,
                 instance_id: str | None = None, context_analyzer: ContextAnalyzer = analyze_context) -> None:
        self.container = container
        self.context_analyzer = context_analyzer
        self.clock = clock
        self.instance_id = instance_id or uuid.uuid4().hex
        self._semaphore = asyncio.Semaphore(container.settings.report_concurrency)

    def _request(self, body: dict) -> dict:
        nested = body.get("input") if isinstance(body.get("input"), dict) else {}

        def value(name: str, default: Any) -> Any:
            return copy.deepcopy(nested.get(name, body.get(name, default)))

        input_doc = {
            "manualText": str(value("manualText", "") or ""),
            "metrics": value("metrics", []) or [],
            # fileIds 与不可变描述符保留；旧文档的敏感/二进制兼容字段绝不写入新作业。
            "fileIds": value("fileIds", []) or [],
            "files": value("files", []) or [],
        }
        return {
            "idempotencyKey": str(body.get("idempotencyKey") or ""),
            "reportId": body.get("reportId"),
            "inputRevision": int(body.get("inputRevision") or 1),
            "attempt": int(body.get("attempt") or 1),
            "input": input_doc,
        }

    @staticmethod
    def _hash(request: dict) -> str:
        canonical = json.dumps(request, ensure_ascii=False, sort_keys=True,
                               separators=(",", ":"), default=str)
        return hashlib.sha256(canonical.encode()).hexdigest()

    def _existing_hash(self, job: dict) -> str:
        if job.get("requestHash"):
            return str(job["requestHash"])
        request = job.get("request")
        if not request:
            request = {
                "idempotencyKey": job.get("idempotencyKey"),
                "reportId": job.get("businessId"),
                "inputRevision": int(job.get("inputRevision") or 1),
                "attempt": int(job.get("attempt") or 1),
                "input": job.get("input") or {},
            }
            # 老文档缺少后来新增的空描述符字段时按同一规范化规则补齐。
            request = self._request(request)
        return self._hash(request)

    async def accept(self, body: dict) -> tuple[dict, bool]:
        request = self._request(body)
        key = request["idempotencyKey"]
        report_id = request["reportId"]
        if not key or not isinstance(report_id, int) or isinstance(report_id, bool):
            raise ValueError("缺少 idempotencyKey 或合法 reportId")
        request_hash = self._hash(request)

        existing = await self.container.mongo.ai_jobs.find_one({"idempotencyKey": key})
        if existing:
            return self._existing_response(existing, request_hash), False

        now = self.clock()
        job_id = uuid.uuid4().hex
        doc = {
            "jobId": job_id,
            "idempotencyKey": key,
            "requestHash": request_hash,
            "request": request,
            "businessId": report_id,
            "inputRevision": request["inputRevision"],
            "attempt": request["attempt"],
            "status": "QUEUED",
            "stage": "queued",
            "progress": 0,
            "runCount": 0,
            "maxRuns": self.container.settings.report_max_runs,
            "fencingToken": 0,
            "syncStatus": "NOT_READY",
            "nextRetryAt": now,
            "createdAt": now,
            "updatedAt": now,
            "input": request["input"],
        }
        try:
            await self.container.mongo.ai_jobs.insert_one(doc)
        except DuplicateKeyError:
            existing = await self.container.mongo.ai_jobs.find_one({"idempotencyKey": key})
            if existing:
                return self._existing_response(existing, request_hash), False
            raise
        return {"jobId": job_id, "status": "QUEUED"}, True

    def _existing_response(self, existing: dict, request_hash: str) -> dict:
        if self._existing_hash(existing) != request_hash:
            raise JobRequestConflict("同一 idempotencyKey 的报告输入或作业坐标不一致")
        return {"jobId": existing["jobId"], "status": existing["status"]}

    def _recoverable_filter(self, now: datetime) -> list[dict]:
        return [
            {"status": "QUEUED"},
            {"status": "RETRY_WAIT",
             "$or": [{"nextRetryAt": {"$lte": now}},
                     {"nextRetryAt": {"$exists": False}}, {"nextRetryAt": None}]},
            {"status": "RUNNING",
             "$or": [{"leaseExpiresAt": {"$lte": now}},
                     {"leaseExpiresAt": {"$exists": False}}, {"leaseExpiresAt": None}]},
        ]

    async def claim(self, job_id: str) -> dict | None:
        """原子领取 QUEUED/RETRY_WAIT/到期 RUNNING，并递增 fencingToken 与 runCount。"""
        now = self.clock()
        owner = f"{self.instance_id}:{uuid.uuid4().hex}"
        return await self.container.mongo.ai_jobs.find_one_and_update(
            {"jobId": job_id,
             "$and": [
                 {"$or": self._recoverable_filter(now)},
                 {"$or": [{"runCount": {"$lt": self.container.settings.report_max_runs}},
                           {"runCount": {"$exists": False}}]},
             ]},
            {"$set": {"status": "RUNNING", "stage": "analyzing", "progress": 30,
                      "leaseOwner": owner,
                      "leaseExpiresAt": now + timedelta(seconds=self.container.settings.report_lease_seconds),
                      "maxRuns": self.container.settings.report_max_runs, "updatedAt": now},
             "$inc": {"fencingToken": 1, "runCount": 1},
             "$unset": {"nextRetryAt": ""}},
            return_document=ReturnDocument.AFTER,
        )

    async def run_job(self, job_id: str) -> bool:
        """执行一次可领取作业；返回是否在本轮确定了分析终态。"""
        async with self._semaphore:
            claimed = await self.claim(job_id)
            if not claimed:
                if await self._fail_expired_final_run(job_id):
                    return True
                return False
            heartbeat = asyncio.create_task(self._heartbeat(claimed))
            try:
                try:
                    status, result = await self._analyze_claimed(claimed)
                except asyncio.CancelledError:
                    # 进程关闭时不伪造失败；RUNNING 租约到期后由恢复器接管。
                    raise
                except Exception as exc:
                    logger.warning("报告分析执行失败 job=%s run=%s exception=%s",
                                   job_id, claimed.get("runCount"), type(exc).__name__)
                    return await self._run_failed(claimed, exc)

                try:
                    return await self.complete(claimed, status, result)
                except asyncio.CancelledError:
                    raise
                except Exception as exc:
                    # 终态 CAS/结果投影的基础设施故障不是模型失败，保留租约由恢复轮次处理。
                    logger.warning("报告终态提交待恢复 job=%s exception=%s", job_id, type(exc).__name__)
                    return False
            finally:
                heartbeat.cancel()
                with suppress(asyncio.CancelledError):
                    await heartbeat

    async def _analyze_claimed(self, claimed: dict) -> tuple[str, dict]:
        input_doc = claimed.get("input") or {}
        request = claimed.get("request") or {}
        files = copy.deepcopy(input_doc.get("files") or [])
        legacy_file_ids = copy.deepcopy(input_doc.get("fileIds") or [])
        if not files and not legacy_file_ids and input_doc.get("binaryFiles"):
            # 只读取旧文档的附件存在性，绝不读取或重新持久化二进制内容。
            legacy_file_ids = ["legacy-binary-files"]
        sources = await self.container.report_source_service.extract(
            report_id=claimed.get("businessId") or request.get("reportId"),
            input_revision=int(claimed.get("inputRevision") or request.get("inputRevision") or 1),
            attempt=int(claimed.get("attempt") or request.get("attempt") or 1),
            idempotency_key=str(claimed.get("idempotencyKey") or request.get("idempotencyKey") or ""),
            files=files,
            legacy_file_ids=legacy_file_ids,
            manual_text=str(input_doc.get("manualText") or ""),
            metrics=copy.deepcopy(input_doc.get("metrics") or []),
        )
        extraction_warnings = [self._warning_dict(item) for item in sources.warnings]
        extraction_references = copy.deepcopy(sources.source_references)
        if sources.status != "READY":
            result = self._empty_analysis_result()
            result["warnings"] = extraction_warnings
            result["sourceReferences"] = extraction_references
            if sources.status == "NEEDS_INPUT":
                result["needsInput"] = [item["message"] for item in extraction_warnings
                                        if item.get("severity") == "BLOCKING" and item.get("message")]
            return sources.status, result

        # 只有所有来源 READY 才允许调用模型。
        result = dict(await self.context_analyzer(self.container, sources.context))
        status = str(result.pop("status", "SUCCEEDED"))
        if status not in {"SUCCEEDED", "NEEDS_INPUT", "FAILED"}:
            raise ValueError(f"分析器返回未知状态: {status}")
        model_warnings = [self._warning_dict(item) for item in result.get("warnings") or []]
        result["warnings"] = extraction_warnings + model_warnings
        result["sourceReferences"] = extraction_references + copy.deepcopy(
            result.get("sourceReferences") or [])
        result.setdefault("modelMetadata", self._default_model_metadata())
        result.setdefault("confidence", None)

        blocking = any(item.get("severity") == "BLOCKING" for item in result["warnings"])
        incomplete = any(not isinstance(item, dict) or item.get("status") != "COMPLETE"
                         for item in result["sourceReferences"])
        if status == "SUCCEEDED" and (blocking or incomplete):
            status = "NEEDS_INPUT"
            if not blocking:
                result["warnings"].append({
                    "code": "SOURCE_QUALITY_GATE", "severity": "BLOCKING",
                    "message": "报告来源不完整，不能生成待审核结果", "sourceRef": None,
                })
            needs_input = list(result.get("needsInput") or [])
            for item in result["warnings"]:
                if (item.get("severity") == "BLOCKING" and item.get("message")
                        and item["message"] not in needs_input):
                    needs_input.append(item["message"])
            result["needsInput"] = needs_input
        return status, result

    @staticmethod
    def _warning_dict(warning) -> dict:
        if isinstance(warning, dict):
            return copy.deepcopy(warning)
        converter = getattr(warning, "to_dict", None)
        if converter is None:
            raise ValueError("报告告警结构不符合契约")
        return converter()

    def _default_model_metadata(self) -> dict:
        return {
            "model": self.container.settings.llm_model,
            "promptVersion": "report-v2",
            "parserVersion": "document-v1",
        }

    def _empty_analysis_result(self) -> dict:
        return {
            "summary": "", "abnormalItems": [], "needsInput": [], "confidence": None,
            "warnings": [], "sourceReferences": [],
            "modelMetadata": self._default_model_metadata(),
        }

    async def _heartbeat(self, claimed: dict) -> None:
        interval = self.container.settings.report_heartbeat_seconds
        while True:
            await asyncio.sleep(interval)
            try:
                result = await self.container.mongo.ai_jobs.update_one(
                    {"jobId": claimed["jobId"], "status": "RUNNING",
                     "leaseOwner": claimed["leaseOwner"],
                     "fencingToken": claimed["fencingToken"]},
                    {"$set": {"leaseExpiresAt": self.clock() + timedelta(seconds=self.container.settings.report_lease_seconds),
                              "updatedAt": self.clock()}},
                )
                if result.modified_count != 1:
                    return
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                logger.warning("报告作业心跳暂时失败 job=%s exception=%s",
                               claimed["jobId"], type(exc).__name__)

    async def _run_failed(self, claimed: dict, exc: Exception) -> bool:
        run_count = int(claimed.get("runCount", 1))
        transient = self._transient_analysis_error(exc)
        error, code = self._safe_analysis_error(exc)
        if transient and run_count < self.container.settings.report_max_runs:
            now = self.clock()
            delay = min(60.0, 5.0 * (2 ** max(0, run_count - 1)))
            await self.container.mongo.ai_jobs.update_one(
                {"jobId": claimed["jobId"], "status": "RUNNING",
                 "leaseOwner": claimed["leaseOwner"], "fencingToken": claimed["fencingToken"]},
                {"$set": {"status": "RETRY_WAIT", "stage": "retry_wait",
                          "error": error, "nextRetryAt": now + timedelta(seconds=delay),
                          "updatedAt": now},
                 "$unset": {"leaseOwner": "", "leaseExpiresAt": ""}},
            )
            return False
        result = self._empty_analysis_result()
        result.update({
            "error": error,
            "warnings": [{"code": code, "severity": "BLOCKING",
                          "message": error, "sourceRef": None}],
        })
        return await self.complete(claimed, "FAILED", result)

    @staticmethod
    def _transient_analysis_error(exc: Exception) -> bool:
        if isinstance(exc, OcrWorkerError):
            return exc.retryable
        if isinstance(exc, JavaRejected):
            return False
        return isinstance(exc, (LlmUnavailable, JavaUnavailable))

    @staticmethod
    def _safe_analysis_error(exc: Exception) -> tuple[str, str]:
        """异常内部细节可能含上游地址或输入，不把原文写入作业/回调。"""
        if isinstance(exc, OcrWorkerError):
            return (exc.message or "OCR 处理失败")[:480], exc.code
        if isinstance(exc, JavaRejected):
            return "业务服务拒绝了报告附件请求", exc.code
        if isinstance(exc, JavaUnavailable):
            return "业务文件服务暂时不可用，请稍后重试", "JAVA_UNAVAILABLE"
        if isinstance(exc, LlmUnavailable):
            return "模型服务暂时不可用，请稍后重试", "LLM_UNAVAILABLE"
        return "报告分析遇到确定性执行错误", "ANALYSIS_FAILED"

    async def complete(self, claimed: dict, status: str, result: dict) -> bool:
        """先单文档 CAS 终态 + terminalOutcome，再做可重复的结果和回调投影。"""
        if status not in TERMINAL:
            raise ValueError("终态状态不合法")
        now = self.clock()
        result_version = int(claimed.get("resultVersion") or 0) + 1
        outcome = copy.deepcopy(result)
        outcome.update({"status": status, "resultVersion": result_version, "finishedAt": now})
        outcome.setdefault("summary", "")
        outcome.setdefault("abnormalItems", [])
        outcome.setdefault("needsInput", [])
        outcome.setdefault("warnings", [])
        outcome.setdefault("sourceReferences", [])
        outcome.setdefault("modelMetadata", self._default_model_metadata())
        if status == "SUCCEEDED":
            blocking = any(isinstance(item, dict) and item.get("severity") == "BLOCKING"
                           for item in outcome["warnings"])
            incomplete = any(not isinstance(item, dict) or item.get("status") != "COMPLETE"
                             for item in outcome["sourceReferences"])
            if blocking or incomplete:
                status = "NEEDS_INPUT"
                outcome["status"] = status
                if not blocking:
                    outcome["warnings"].append({
                        "code": "SOURCE_QUALITY_GATE", "severity": "BLOCKING",
                        "message": "报告来源不完整，不能生成待审核结果", "sourceRef": None,
                    })
                needs_input = list(outcome.get("needsInput") or [])
                for item in outcome["warnings"]:
                    if (isinstance(item, dict) and item.get("severity") == "BLOCKING"
                            and item.get("message") and item["message"] not in needs_input):
                        needs_input.append(item["message"])
                outcome["needsInput"] = needs_input
        stage = {"SUCCEEDED": "done", "FAILED": "failed",
                 "NEEDS_INPUT": "needs_input", "CANCELLED": "cancelled"}[status]
        updated = await self.container.mongo.ai_jobs.update_one(
            {"jobId": claimed["jobId"], "status": "RUNNING",
             "leaseOwner": claimed.get("leaseOwner"), "fencingToken": claimed.get("fencingToken")},
            {"$set": {"status": status, "stage": stage,
                      "progress": 100 if status == "SUCCEEDED" else int(claimed.get("progress") or 30),
                      "resultVersion": result_version, "terminalOutcome": outcome,
                      "error": outcome.get("error"), "finishedAt": now,
                      "syncStatus": "PENDING", "updatedAt": now},
             "$unset": {"leaseOwner": "", "leaseExpiresAt": "", "nextRetryAt": ""}},
        )
        if updated.modified_count != 1:
            logger.info("旧报告执行者被 fencing 拒绝 job=%s token=%s",
                        claimed["jobId"], claimed.get("fencingToken"))
            return False
        job = await self.container.mongo.ai_jobs.find_one({"jobId": claimed["jobId"]})
        if job:
            try:
                await self.project_terminal(job)
            except Exception as exc:
                # 终态已经 CAS 成功，回调/投影故障只留给恢复器，不再进入分析失败状态机。
                logger.warning("报告终态后投影待恢复 job=%s exception=%s",
                               claimed["jobId"], type(exc).__name__)
        return True

    async def _restore_legacy_outcome(self, job: dict, result_version: int) -> dict | None:
        row = await self.container.mongo.report_results.find_one(
            {"jobId": job["jobId"], "resultVersion": result_version})
        if not row or not isinstance(row.get("result"), dict):
            logger.error("旧报告终态缺少可信结果，等待人工对账 job=%s", job["jobId"])
            return None
        coordinates = (
            ("reportId", "businessId"), ("inputRevision", "inputRevision"), ("attempt", "attempt"),
        )
        if any(row.get(source) is not None and row.get(source) != job.get(target)
               for source, target in coordinates):
            logger.error("旧报告结果坐标不一致，等待人工对账 job=%s", job["jobId"])
            return None
        if row.get("status") is not None and row.get("status") != job.get("status"):
            logger.error("旧报告结果状态不一致，等待人工对账 job=%s", job["jobId"])
            return None
        outcome = copy.deepcopy(row["result"])
        outcome.update({
            "status": job["status"], "resultVersion": result_version,
            "finishedAt": row.get("createdAt") or job.get("finishedAt") or self.clock(),
        })
        return outcome

    async def project_terminal(self, job: dict) -> bool:
        """从不可变 terminalOutcome 幂等投影；异常只影响 syncStatus/delivery。"""
        status = job.get("status")
        result_version = int(job.get("resultVersion") or 0)
        if status not in TERMINAL or result_version <= 0:
            return False
        outcome = job.get("terminalOutcome") or {}
        legacy_restored = False
        if not outcome:
            # 旧版本先写 report_results、后写 terminalOutcome。只能恢复原结果，不能编造空终态回调。
            outcome = await self._restore_legacy_outcome(job, result_version)
            if outcome is None:
                await self._set_sync(job, "REVIEW_REQUIRED")
                return False
            restored = await self.container.mongo.ai_jobs.update_one(
                {"jobId": job["jobId"], "status": status, "resultVersion": result_version,
                 "$or": [{"terminalOutcome": {"$exists": False}}, {"terminalOutcome": None}]},
                {"$set": {"terminalOutcome": outcome, "updatedAt": self.clock()}},
            )
            legacy_restored = True
            if restored.modified_count != 1:
                current = await self.container.mongo.ai_jobs.find_one({"jobId": job["jobId"]})
                outcome = (current or {}).get("terminalOutcome") or {}
                if not outcome:
                    return False
        result_version = int(outcome.get("resultVersion") or result_version)
        result = {key: copy.deepcopy(value) for key, value in outcome.items()
                  if key not in {"status", "resultVersion", "finishedAt"}}
        result.setdefault("summary", "")
        result.setdefault("abnormalItems", [])
        result.setdefault("needsInput", [])
        result.setdefault("warnings", [])
        result.setdefault("sourceReferences", [])
        result.setdefault("modelMetadata", self._default_model_metadata())
        digest = report_result_digest(result)
        try:
            await self.container.mongo.report_results.update_one(
                {"jobId": job["jobId"], "resultVersion": result_version},
                {"$setOnInsert": {
                    "jobId": job["jobId"], "reportId": job["businessId"],
                    "inputRevision": job["inputRevision"], "attempt": job["attempt"],
                    "status": status, "resultVersion": result_version,
                    "resultDigest": digest, "result": result,
                    "createdAt": outcome.get("finishedAt") or job.get("finishedAt") or self.clock(),
                }},
                upsert=True,
            )
            if legacy_restored:
                # $setOnInsert 不会补旧行；只恢复缺失的新坐标/摘要，已有内容保持不可变。
                row = await self.container.mongo.report_results.find_one(
                    {"jobId": job["jobId"], "resultVersion": result_version})
                if not row:
                    raise RuntimeError("旧报告结果投影后不可读")
                expected = {
                    "reportId": job["businessId"], "inputRevision": job["inputRevision"],
                    "attempt": job["attempt"], "status": status,
                    "resultDigest": report_result_digest(row["result"]),
                    "createdAt": outcome.get("finishedAt") or job.get("finishedAt") or self.clock(),
                }
                backfill = {key: copy.deepcopy(value) for key, value in expected.items()
                            if row.get(key) is None}
                if backfill:
                    await self.container.mongo.report_results.update_one(
                        {"jobId": job["jobId"], "resultVersion": result_version},
                        {"$set": backfill},
                    )
        except Exception as exc:
            logger.warning("报告结果投影待恢复 job=%s exception=%s", job["jobId"], type(exc).__name__)
            await self._set_sync(job, "PROJECTION_PENDING")
            return False

        delivered = False
        try:
            delivered = await send_report_event(
                self.container, job, status=status, result_version=result_version, result=result)
        except Exception as exc:
            # 回调/网络/Mongo 投影异常与分析异常彻底隔离。
            logger.warning("报告回调调度待恢复 job=%s exception=%s", job["jobId"], type(exc).__name__)
        event_id = report_event_id(job["jobId"], result_version, status)
        delivery = await self.container.mongo.callback_deliveries.find_one({"eventId": event_id})
        sync_status = "DELIVERED" if delivered else (delivery or {}).get("status", "RETRY_WAIT")
        await self._set_sync(job, sync_status)
        return delivered

    async def _set_sync(self, job: dict, sync_status: str) -> None:
        await self.container.mongo.ai_jobs.update_one(
            {"jobId": job["jobId"], "status": job["status"],
             "resultVersion": job.get("resultVersion")},
            {"$set": {"syncStatus": sync_status, "updatedAt": self.clock()}},
        )

    async def _fail_expired_final_run(self, job_id: str) -> bool:
        job = await self.container.mongo.ai_jobs.find_one({"jobId": job_id})
        if not job or job.get("status") != "RUNNING":
            return False
        if int(job.get("runCount", 0)) < self.container.settings.report_max_runs:
            return False
        expires = job.get("leaseExpiresAt")
        if expires is not None and expires > self.clock():
            return False
        return await self.complete(job, "FAILED", {
            "summary": "", "abnormalItems": [], "needsInput": [],
            "error": "报告分析在最后执行租约期间中断，请由业务侧显式重试",
        })

    async def cancel(self, job_id: str) -> dict:
        job = await self.container.mongo.ai_jobs.find_one({"jobId": job_id})
        if not job:
            raise LookupError("作业不存在")
        if job.get("status") == "CANCELLED":
            return job
        if job.get("status") not in ACTIVE:
            raise JobRequestConflict("终态作业不能取消")
        now = self.clock()
        result_version = int(job.get("resultVersion") or 0) + 1
        outcome = {"status": "CANCELLED", "summary": "", "abnormalItems": [], "needsInput": [],
                   "resultVersion": result_version, "finishedAt": now}
        cancelled = await self.container.mongo.ai_jobs.find_one_and_update(
            {"jobId": job_id, "status": {"$in": sorted(ACTIVE)}},
            {"$set": {"status": "CANCELLED", "stage": "cancelled", "cancelRequested": True,
                      "terminalOutcome": outcome, "resultVersion": result_version,
                      "finishedAt": now, "syncStatus": "PENDING", "updatedAt": now},
             "$unset": {"leaseOwner": "", "leaseExpiresAt": "", "nextRetryAt": ""}},
            return_document=ReturnDocument.AFTER,
        )
        if not cancelled:
            current = await self.container.mongo.ai_jobs.find_one({"jobId": job_id})
            if current and current.get("status") == "CANCELLED":
                return current
            raise JobRequestConflict("作业状态已变化，不能取消")
        try:
            await self.project_terminal(cancelled)
        except Exception as exc:
            logger.warning("取消终态的回调投影待恢复 job=%s exception=%s", job_id, type(exc).__name__)
        return await self.container.mongo.ai_jobs.find_one({"jobId": job_id})

    async def recover_once(self) -> dict[str, int]:
        """重启后的单轮恢复：先接管活动作业，再补做终态结果/回调投影。"""
        now = self.clock()
        batch = min(100, self.container.settings.recovery_batch_size)
        cursor = self.container.mongo.ai_jobs.find({"$or": self._recoverable_filter(now)}).limit(batch)
        candidates = await cursor.to_list(length=batch)
        finished = 0
        for candidate in candidates:
            try:
                if await self.run_job(candidate["jobId"]):
                    finished += 1
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                logger.warning("报告作业恢复暂时失败 job=%s exception=%s",
                               candidate.get("jobId"), type(exc).__name__)

        terminal_filter = {
            "status": {"$in": sorted(TERMINAL)},
            "$or": [{"syncStatus": {"$in": ["PENDING", "RETRY_WAIT", "PROJECTION_PENDING"]}},
                    {"syncStatus": {"$exists": False}}],
        }
        terminal_cursor = self.container.mongo.ai_jobs.find(terminal_filter).limit(batch)
        projected = 0
        for job in await terminal_cursor.to_list(length=batch):
            try:
                if await self.project_terminal(job):
                    projected += 1
            except Exception as exc:
                logger.warning("终态投影恢复暂时失败 job=%s exception=%s",
                               job.get("jobId"), type(exc).__name__)
        return {"candidates": len(candidates), "finished": finished, "projected": projected}


_service: ReportJobService | None = None
_service_container: Container | None = None


def get_report_job_service(container: Container) -> ReportJobService:
    global _service, _service_container
    if _service is None or _service_container is not container:
        _service = ReportJobService(container)
        _service_container = container
    return _service
