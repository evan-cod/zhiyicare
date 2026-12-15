"""从 Java 领取知识版本，维护 Chroma 中可恢复的检索索引。"""

from __future__ import annotations

import asyncio
import logging
from time import monotonic

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.infrastructure.http.java_client import JavaRejected, JavaUnavailable
from zhiyi_ai.parsers.chunker import chunk
from zhiyi_ai.parsers.docx import parse_docx
from zhiyi_ai.parsers.errors import DocumentParseError
from zhiyi_ai.parsers.pdf import parse_pdf

logger = logging.getLogger(__name__)
KNOWLEDGE_PATH = "/internal/v1/ai/knowledge"
_DOCX_CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"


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
            grant = await container.java.knowledge_file_grant(version_id)
            content = await container.java.download_knowledge_file(
                version_id,
                file_id=int(source["fileId"]),
                sha256=str(source.get("sha256") or ""),
                size_bytes=int(source["sizeBytes"]),
                grant=grant,
            )
            text = await _extract_file_text(container, source, content)
        else:
            text = str(source.get("sourceText") or "")

        chunks = chunk(text)
        if not chunks:
            raise DocumentParseError("DOCUMENT_EMPTY", "源内容为空或无法分块，请上传包含正文的文件")

        vectors = await container.embeddings.embed([c.text for c in chunks])
        if len(vectors) != len(chunks):
            raise RuntimeError("embedding response count mismatch")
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
    except JavaRejected as exc:
        code, message = _safe_rejection(exc)
        await _report_failure(container, path, code, message)
        logger.warning("知识文件或授权校验失败 version=%s code=%s", version_id, code)
        raise IngestFailed from exc
    except JavaUnavailable:
        # Java 重启、网络错误或 5xx 不是正文错误，下一轮按计划重新对账。
        raise
    except DocumentParseError as exc:
        await _report_failure(container, path, exc.code, exc.message)
        logger.warning("知识文档解析失败 version=%s code=%s", version_id, exc.code)
        raise IngestFailed from exc
    except Exception as exc:
        await _report_failure(container, path, "INDEXING_FAILED", "索引生成失败，请检查正文或稍后重试")
        logger.warning("知识索引生成失败 version=%s exception=%s", version_id, type(exc).__name__)
        raise IngestFailed from exc

    result = await container.java.post(f"{path}/ingested", {
        "chunkCount": len(chunks),
        "embeddingModel": container.settings.embedding_model,
        "embeddingProfile": embedding_profile(container),
    })
    if result["accepted"]:
        logger.info("知识索引就绪 document=%s version=%s chunks=%s", document_id, version_no, len(chunks))


async def _extract_file_text(container: Container, source: dict, content: bytes) -> str:
    name = str(source.get("originalName") or "").lower()
    content_type = str(source.get("contentType") or "").split(";", 1)[0].strip().lower()
    extension = name.rsplit(".", 1)[-1] if "." in name else ""
    max_chars = container.settings.document_max_chars

    if extension == "pdf" or content_type == "application/pdf":
        pages = await asyncio.to_thread(parse_pdf, content, max_pages=30, max_chars=max_chars)
        if any(not page.text.strip() for page in pages):
            raise DocumentParseError(
                "DOCUMENT_TEXT_MISSING", "PDF 存在无文本层页面，请上传可搜索文本版本，不要上传扫描件"
            )
        text = "\n\n".join(f"【第 {page.number} 页】\n{page.text}" for page in pages).strip()
    elif extension == "docx" or content_type == _DOCX_CONTENT_TYPE:
        text = await asyncio.to_thread(parse_docx, content, max_chars=max_chars)
    elif extension in {"md", "txt"} or content_type in {
        "text/plain", "text/markdown", "text/x-markdown", "application/octet-stream"
    }:
        if len(content) > 512 * 1024:
            raise DocumentParseError("DOCUMENT_TOO_LARGE", "Markdown/TXT 文件不能超过 512 KiB")
        try:
            text = content.decode("utf-8-sig")
        except UnicodeDecodeError as exc:
            raise DocumentParseError("DOCUMENT_TEXT_ENCODING", "Markdown/TXT 必须使用 UTF-8 编码") from exc
    else:
        raise DocumentParseError("DOCUMENT_TYPE_MISMATCH", "仅支持 Markdown、TXT、PDF 或新版 DOCX 文件")

    if _utf16_length(text) > max_chars:
        raise DocumentParseError("DOCUMENT_TEXT_TOO_LARGE", f"抽取正文不能超过 {max_chars} 个字符")
    return text


def _utf16_length(text: str) -> int:
    return len(text.encode("utf-16-le")) // 2


def _safe_rejection(exc: JavaRejected) -> tuple[str, str]:
    messages = {
        "FILE_GRANT_INVALID": "文件授权响应无效，请稍后重试",
        "FILE_DESCRIPTOR_INVALID": "历史版本缺少有效文件摘要，请重新上传",
        "FILE_SHA256_MISSING": "文件响应缺少完整性摘要，请重新导入",
        "FILE_INTEGRITY_MISMATCH": "文件完整性校验失败，请重新上传原件",
        "FILE_SIZE_MISMATCH": "文件大小与版本记录不一致，请重新上传原件",
        "DOCUMENT_TOO_LARGE": "知识文件超过 20 MiB 限制",
        "JAVA_REDIRECT_REJECTED": "文件服务返回了不允许的重定向",
        "JAVA_REQUEST_REJECTED": "文件版本已失效或授权被拒绝，请刷新后重试",
    }
    code = exc.code if exc.code in messages else "JAVA_REQUEST_REJECTED"
    return code, messages[code]


async def _report_failure(container: Container, path: str, code: str, message: str) -> None:
    # 只回传白名单式安全 code/message，不回传异常堆栈、正文、grant 或上游响应。
    await container.java.post(f"{path}/ingest-failed", {"code": code, "message": message})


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
