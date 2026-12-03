from __future__ import annotations

from fastapi import APIRouter, BackgroundTasks, HTTPException

from zhiyi_ai.application.dependencies import get_container
from zhiyi_ai.application.knowledge_ingest import IngestError, ingest_and_report

router = APIRouter(prefix="/internal/v1/knowledge-jobs", tags=["knowledge"])


@router.post("")
async def create_job(body: dict, background: BackgroundTasks):
    version_id = body.get("versionId")
    if not isinstance(version_id, int):
        raise HTTPException(status_code=422, detail="缺少 versionId")
    container = get_container()
    # 先登记作业，再触发执行；BackgroundTasks 不是唯一恢复依据
    job_id = f"ingest-{version_id}"
    await container.mongo.knowledge_ingestions.update_one(
        {"idempotencyKey": job_id},
        {"$setOnInsert": {"versionId": version_id, "status": "QUEUED", "createdAt": __import__("datetime").datetime.utcnow()}},
        upsert=True,
    )
    background.add_task(_run_ingest, version_id)
    return {"jobId": job_id, "status": "QUEUED"}


async def _run_ingest(version_id: int) -> None:
    import logging
    from zhiyi_ai.application.dependencies import get_container as gc
    from zhiyi_ai.application.knowledge_ingest import ingest_version
    logger = logging.getLogger(__name__)
    container = gc()
    try:
        result = await ingest_version(container, version_id)
        await container.mongo.knowledge_ingestions.update_one(
            {"idempotencyKey": f"ingest-{version_id}"},
            {"$set": {"status": "READY", "chunkCount": result["chunkCount"],
                      "embeddingProfile": result["embeddingProfile"]}})
    except Exception as exc:
        await container.mongo.knowledge_ingestions.update_one(
            {"idempotencyKey": f"ingest-{version_id}"},
            {"$set": {"status": "FAILED", "error": str(exc)[:480]}})
        await ingest_and_report(container, version_id)
        logger.exception("知识导入失败 version=%s", version_id)


@router.get("/{job_id}")
async def get_job(job_id: str):
    container = get_container()
    row = await container.mongo.knowledge_ingestions.find_one({"idempotencyKey": job_id})
    if not row:
        raise HTTPException(status_code=404, detail="作业不存在")
    row.pop("_id", None)
    return row
