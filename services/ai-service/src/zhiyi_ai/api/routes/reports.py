"""报告内部路由：只负责受理、查询与协作取消，执行统一交给 ReportJobService。"""

from __future__ import annotations

import logging

from fastapi import APIRouter, BackgroundTasks, HTTPException

from zhiyi_ai.application.dependencies import Container, get_container
from zhiyi_ai.application.report_jobs import (
    TERMINAL,
    JobRequestConflict,
    get_report_job_service,
)

logger = logging.getLogger(__name__)
router = APIRouter(prefix="/internal/v1/report-jobs", tags=["reports"])


async def _run_job_safely(container: Container, job_id: str) -> None:
    try:
        await get_report_job_service(container).run_job(job_id)
    except Exception:
        # Mongo 等基础设施异常留给持久恢复器；不能在 BackgroundTasks 中静默吞掉。
        logger.exception("报告后台作业异常 job=%s", job_id)


@router.post("", status_code=202)
async def create_job(body: dict, background: BackgroundTasks):
    container = get_container()
    service = get_report_job_service(container)
    try:
        response, created = await service.accept(body)
    except JobRequestConflict as exc:
        raise HTTPException(status_code=409, detail=str(exc)) from exc
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc

    # 新作业与传输重试的未完成作业都可触发一次执行；原子 claim 防止重复模型调用。
    if created or response.get("status") in {"QUEUED", "RETRY_WAIT"}:
        background.add_task(_run_job_safely, container, response["jobId"])
    return response


@router.post("/{job_id}/cancel")
async def cancel_job(job_id: str):
    try:
        job = await get_report_job_service(get_container()).cancel(job_id)
    except LookupError as exc:
        raise HTTPException(status_code=404, detail=str(exc)) from exc
    except JobRequestConflict as exc:
        raise HTTPException(status_code=409, detail=str(exc)) from exc
    return _job_view(job)


@router.get("/{job_id}")
async def get_job(job_id: str):
    job = await get_container().mongo.ai_jobs.find_one({"jobId": job_id})
    if not job:
        raise HTTPException(status_code=404, detail="作业不存在")
    return _job_view(job)


def _job_view(job: dict) -> dict:
    return {
        "jobId": job["jobId"],
        "reportId": job["businessId"],
        "status": job["status"],
        "stage": job.get("stage"),
        "progress": job.get("progress", 0),
        "inputRevision": job.get("inputRevision"),
        "attempt": job.get("attempt"),
        "resultVersion": job.get("resultVersion"),
        "syncStatus": job.get("syncStatus", "NOT_READY"),
        "runCount": job.get("runCount", 0),
        "maxRuns": job.get("maxRuns"),
        "updatedAt": job.get("updatedAt"),
        "finishedAt": job.get("finishedAt"),
        "error": job.get("error"),
    }


@router.get("/{job_id}/result")
async def get_result(job_id: str):
    container = get_container()
    job = await container.mongo.ai_jobs.find_one({"jobId": job_id})
    if not job:
        raise HTTPException(status_code=404, detail="作业不存在")
    if job.get("status") not in TERMINAL:
        raise HTTPException(status_code=409, detail="作业尚未终结，结果不可读")
    result_version = int(job.get("resultVersion") or 0)
    if result_version <= 0 or not job.get("terminalOutcome"):
        raise HTTPException(status_code=404, detail="终态结果尚未持久化")
    row = await container.mongo.report_results.find_one(
        {"jobId": job_id, "resultVersion": result_version}
    )
    if not row:
        # Java 对账收到 404 时保留 QUEUED/RUNNING，下轮低频恢复再读取。
        raise HTTPException(status_code=404, detail="结果尚未投影")
    if (row.get("reportId") != job.get("businessId")
            or row.get("inputRevision") != job.get("inputRevision")
            or row.get("attempt") != job.get("attempt")):
        logger.error("报告结果坐标不一致 job=%s", job_id)
        raise HTTPException(status_code=409, detail="结果坐标不一致")
    return {
        "jobId": job_id,
        "reportId": job["businessId"],
        "inputRevision": job["inputRevision"],
        "attempt": job["attempt"],
        "status": job["status"],
        "resultVersion": result_version,
        "resultDigest": row["resultDigest"],
        "syncStatus": job.get("syncStatus"),
        "result": row["result"],
    }
