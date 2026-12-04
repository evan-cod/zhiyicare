"""从 Java 领取知识版本，维护 Chroma 中可恢复的检索索引。"""

from __future__ import annotations

import asyncio
import logging
from time import monotonic

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.infrastructure.http.java_client import JavaUnavailable
from zhiyi_ai.parsers.chunker import chunk
from zhiyi_ai.parsers.plain import extract_text

logger = logging.getLogger(__name__)
KNOWLEDGE_PATH = "/internal/v1/ai/knowledge"


class IngestFailed(RuntimeError):
    """索引失败已回报，待导入版本可按用户操作立即重试。"""


async def ingest_version(container: Container, version_id: int) -> None:
    path = f"{KNOWLEDGE_PATH}/versions/{version_id}"
    if not (await container.java.post(f"{path}/started"))["accepted"]:
        return
    try:
        source = await container.java.get(f"{path}/source")
        document_id = int(source["documentId"])
        version_no = int(source["versionNo"])
        title = str(source["title"])

        if source.get("hasFile"):
            content = await container.java.download_file(int(source["fileId"]))
            text = extract_text(content, filename=title)
        else:
            text = str(source.get("sourceText") or "")

        chunks = chunk(text)
        if not chunks:
            raise ValueError("源内容为空或无法分块")

        vectors = await container.embeddings.embed([c.text for c in chunks])
        if len(vectors) != len(chunks):
            raise RuntimeError("向量模型返回数量与文档片段数量不一致")
        payload = [{
            "chunkId": f"d{document_id}-v{version_no}-c{c.chunk_index}",
            "documentId": document_id,
            "documentTitle": title,
            "documentVersion": version_no,
            "section": c.section,
            "chunkIndex": c.chunk_index,
            "text": c.text,
        } for c in chunks]
        await asyncio.to_thread(container.vectors.replace, payload, vectors)
    except JavaUnavailable:
        # Java 重启或版本刚被删除。下一轮重读计划，避免把暂时的连接失败标成正文错误。
        raise
    except Exception as exc:
        await container.java.post(f"{path}/ingest-failed",
                                  {"message": "索引生成失败，请检查正文或稍后重试"})
        logger.warning("知识索引生成失败 version=%s exception=%s", version_id, type(exc).__name__)
        raise IngestFailed from exc

    result = await container.java.post(f"{path}/ingested", {
        "chunkCount": len(chunks),
        "embeddingModel": container.settings.embedding_model,
        "embeddingProfile": embedding_profile(container),
    })
    if result["accepted"]:
        logger.info("知识索引就绪 document=%s version=%s chunks=%s", document_id, version_no, len(chunks))


def embedding_profile(container: Container) -> str:
    return f"{container.settings.embedding_model}:{container.embeddings.dimensions}"


async def maintain_index(container: Container) -> None:
    """单实例 AI 服务内依序处理，重启后按计划恢复，缺失向量可由源正文重建。"""
    retry_after: dict[int, float] = {}
    while True:
        try:
            plan = await container.java.get(f"{KNOWLEDGE_PATH}/index-plan")
            keep = {(row["documentId"], row["versionNo"]) for row in plan}
            retry_after = {row["versionId"]: retry_after[row["versionId"]]
                           for row in plan if row["versionId"] in retry_after}
            counts = await asyncio.to_thread(container.vectors.reconcile, keep)
            current_profile = embedding_profile(container)
            for row in plan:
                version_id = row["versionId"]
                key = (row["documentId"], row["versionNo"])
                ready = row["ingestStatus"] == "READY"
                if ready and (row["embeddingProfile"] == current_profile and
                              counts.get(key, 0) == row["chunkCount"]):
                    continue
                if retry_after.get(version_id, 0) > monotonic():
                    continue
                try:
                    await ingest_version(container, version_id)
                except IngestFailed:
                    if ready:
                        retry_after[version_id] = monotonic() + 30
                except Exception as exc:
                    logger.warning("知识索引作业将重新对账 version=%s exception=%s", version_id, type(exc).__name__)
                    retry_after[version_id] = monotonic() + 30
                    continue
                break
            else:
                await asyncio.sleep(3)
        except Exception as exc:
            logger.warning("知识索引对账暂时失败 exception=%s", type(exc).__name__)
            await asyncio.sleep(5)
