"""报告分析作业：受理、持久化、后台执行、状态查询。

接口先落 ai_jobs 再返回 202；BackgroundTasks 触发执行。
重复提交同一 idempotencyKey 返回同一作业，不会重复计费。
"""

from __future__ import annotations

import asyncio
import logging
import uuid
from datetime import datetime, timezone

from fastapi import APIRouter, BackgroundTasks, HTTPException

from zhiyi_ai.application.dependencies import get_container
from zhiyi_ai.callbacks.java_callbacks import send_report_event
from zhiyi_ai.graphs.report.analyze import analyze

logger = logging.getLogger(__name__)
router = APIRouter(prefix="/internal/v1/report-jobs", tags=["reports"])
_semaphore: asyncio.Semaphore | None = None


def _limiter() -> asyncio.Semaphore:
    global _semaphore
    if _semaphore is None:
        _semaphore = asyncio.Semaphore(get_container().settings.report_concurrency)
    return _semaphore


@router.post("")
async def create_job(body: dict, background: BackgroundTasks):
    container = get_container()
    key = str(body.get("idempotencyKey") or "")
    report_id = body.get("reportId")
    revision = body.get("inputRevision")
    attempt = body.get("attempt")
    if not key or not isinstance(report_id, int):
        raise HTTPException(status_code=422, detail="缺少 idempotencyKey 或 reportId")

    existing = await container.mongo.ai_jobs.find_one({"idempotencyKey": key})
    if existing:
        return {"jobId": existing["jobId"], "status": existing["status"]}

    job_id = uuid.uuid4().hex
    doc = {
        "jobId": job_id,
        "idempotencyKey": key,
        "businessId": report_id,
        "inputRevision": int(revision or 1),
        "attempt": int(attempt or 1),
        "status": "QUEUED",
        "stage": "queued",
        "progress": 0,
        "createdAt": datetime.now(timezone.utc),
        "input": {
            "manualText": str(body.get("manualText") or ""),
            "metrics": body.get("metrics") or [],
            "fileIds": body.get("fileIds") or [],
            "residentName": body.get("residentName"),
        },
    }
    try:
        await container.mongo.ai_jobs.insert_one(doc)
    except Exception:
        again = await container.mongo.ai_jobs.find_one({"idempotencyKey": key})
        if again:
            return {"jobId": again["jobId"], "status": again["status"]}
        raise
    background.add_task(_run_job, job_id)
    return {"jobId": job_id, "status": "QUEUED"}


async def _run_job(job_id: str) -> None:
    try:
        await _run_job_inner(job_id)
    except Exception:
        logger.exception("报告作业执行异常（未被内部捕获） job=%s", job_id)


async def _run_job_inner(job_id: str) -> None:
    container = get_container()
    async with _limiter():
        job = await container.mongo.ai_jobs.find_one({"jobId": job_id})
        if not job or job.get("status") not in ("QUEUED",):
            return
        await container.mongo.ai_jobs.update_one(
            {"jobId": job_id, "status": "QUEUED"},
            {"$set": {"status": "RUNNING", "stage": "analyzing", "progress": 30}})
        try:
            result = await analyze(container, job["input"].get("manualText", ""),
                                   job["input"].get("metrics") or [])
            status = result.pop("status", "SUCCEEDED")
            await container.mongo.report_results.insert_one({
                "jobId": job_id,
                "reportId": job["businessId"],
                "attempt": job["attempt"],
                "resultVersion": 1,
                "result": result,
                "createdAt": datetime.now(timezone.utc),
            })
            await container.mongo.ai_jobs.update_one(
                {"jobId": job_id},
                {"$set": {"status": status, "stage": "done", "progress": 100,
                          "resultVersion": 1, "finishedAt": datetime.now(timezone.utc)}})
            # 分析与 Java 的业务状态是两回事：无论回调是否成功，作业本身的终态已经确定
            logger.info("报告分析完成 job=%s status=%s，开始回调 Java", job_id, status)
            await send_report_event(
                container, job,
                status="NEEDS_INPUT" if status == "NEEDS_INPUT" else "SUCCEEDED",
                summary=result.get("summary", ""),
                abnormal_items=result.get("abnormalItems") or [],
                needs_input=result.get("needsInput") or [],
                result_version=1,
            )
        except Exception as exc:
            logger.exception("报告分析失败 job=%s", job_id)
            await container.mongo.ai_jobs.update_one(
                {"jobId": job_id},
                {"$set": {"status": "FAILED", "stage": "failed",
                          "error": str(exc)[:480], "finishedAt": datetime.now(timezone.utc)}})
            await send_report_event(container, job, status="FAILED", summary="",
                                    abnormal_items=[], needs_input=[], result_version=1)


@router.get("/{job_id}")
async def get_job(job_id: str):
    container = get_container()
    job = await container.mongo.ai_jobs.find_one({"jobId": job_id})
    if not job:
        raise HTTPException(status_code=404, detail="作业不存在")
    return {
        "jobId": job["jobId"],
        "status": job["status"],
        "stage": job.get("stage"),
        "progress": job.get("progress", 0),
        "inputRevision": job.get("inputRevision"),
        "attempt": job.get("attempt"),
        "resultVersion": job.get("resultVersion"),
        "error": job.get("error"),
    }


@router.get("/{job_id}/result")
async def get_result(job_id: str):
    container = get_container()
    row = await container.mongo.report_results.find_one({"jobId": job_id})
    if not row:
        raise HTTPException(status_code=404, detail="结果尚未生成")
    return {"jobId": job_id, "resultVersion": row["resultVersion"], "result": row["result"]}
