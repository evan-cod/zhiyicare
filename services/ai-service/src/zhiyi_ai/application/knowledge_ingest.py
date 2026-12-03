"""知识导入：解析 → 分块 → 嵌入 → 写向量库 → 校验 → 回报 Java。

校验步骤不可省略：写入后必须能按该版本检索到 chunk，
否则不报告成功，避免"发布了一个检索不到的版本"。
"""

from __future__ import annotations

import asyncio
import logging

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.parsers.chunker import chunk
from zhiyi_ai.parsers.plain import extract_text

logger = logging.getLogger(__name__)


class IngestError(RuntimeError):
    pass


async def ingest_version(container: Container, version_id: int) -> dict:
    source = await container.java.get(f"/internal/v1/ai/knowledge/versions/{version_id}/source")
    document_id = int(source["documentId"])
    version_no = int(source["versionNo"])
    title = str(source.get("title") or "")

    if source.get("hasFile"):
        content = await container.java.download_file(int(source["fileId"]))
        text = extract_text(content, filename=title)
    else:
        text = str(source.get("sourceText") or "")

    if not text.strip():
        raise IngestError("源内容为空，无法建立索引")

    chunks = chunk(text)
    if not chunks:
        raise IngestError("分块结果为空，请检查文档结构")

    # 先清理同版本旧向量，重复导入不会产生重复条目
    await asyncio.to_thread(container.vectors.delete_version, document_id, version_no)

    vectors = await container.embeddings.embed([c.text for c in chunks])
    payload = [{
        "chunkId": f"d{document_id}-v{version_no}-c{c.chunk_index}",
        "documentId": document_id,
        "documentTitle": title,
        "documentVersion": version_no,
        "section": c.section,
        "chunkIndex": c.chunk_index,
        "text": c.text,
    } for c in chunks]
    await asyncio.to_thread(container.vectors.add, payload, vectors)

    stored = await asyncio.to_thread(container.vectors.count_for, document_id, version_no)
    if stored != len(chunks):
        raise IngestError(f"向量数量不一致：期望 {len(chunks)}，实际 {stored}")

    profile = f"{container.settings.embedding_model}:{container.embeddings.dimensions}"
    await container.java.post(f"/internal/v1/ai/knowledge/versions/{version_id}/ingested", {
        "chunkCount": len(chunks),
        "embeddingModel": container.settings.embedding_model,
        "embeddingProfile": profile,
    })
    logger.info("知识导入完成 document=%s version=%s chunks=%s", document_id, version_no, len(chunks))
    return {"chunkCount": len(chunks), "embeddingProfile": profile}


async def ingest_and_report(container: Container, version_id: int) -> None:
    try:
        await ingest_version(container, version_id)
    except Exception as exc:  # 任何失败都要回报，不能让版本停在 RUNNING
        logger.exception("知识导入失败 version=%s", version_id)
        try:
            await container.java.post(f"/internal/v1/ai/knowledge/versions/{version_id}/ingest-failed",
                                      {"message": str(exc)[:480]})
        except Exception:
            logger.error("回报导入失败也失败了 version=%s", version_id)
