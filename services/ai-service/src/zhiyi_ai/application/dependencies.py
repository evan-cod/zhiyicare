"""进程级依赖容器。

在 lifespan 中构建一次，路由与图通过 FastAPI Depends 取用。
图中的节点只接收这些端口对象，不读取环境变量、不直接建连接。
"""

from __future__ import annotations

from dataclasses import dataclass

from zhiyi_ai.application.report_sources import ReportSourceService
from zhiyi_ai.core.settings import Settings
from zhiyi_ai.infrastructure.chroma.store import VectorStore
from zhiyi_ai.infrastructure.http.java_client import JavaClient
from zhiyi_ai.infrastructure.llm.chat_client import ChatClient
from zhiyi_ai.infrastructure.llm.embedding_client import EmbeddingClient
from zhiyi_ai.infrastructure.mongo.client import MongoStore
from zhiyi_ai.infrastructure.ocr.subprocess_parser import SubprocessOcr
from zhiyi_ai.parsers.document import DocumentParser


@dataclass
class Container:
    settings: Settings
    mongo: MongoStore
    vectors: VectorStore
    chat: ChatClient
    embeddings: EmbeddingClient
    java: JavaClient
    report_source_service: ReportSourceService


_container: Container | None = None


def build_report_source_service(settings: Settings, java: JavaClient) -> ReportSourceService:
    """按报告专用限制构建解析链；知识库的 DOCX 等能力不混入报告入口。"""
    parser = DocumentParser(
        SubprocessOcr(timeout_seconds=settings.ocr_timeout_seconds),
        allow_ocr=settings.ocr_enabled,
        min_ocr_confidence=settings.ocr_min_confidence,
        max_file_bytes=settings.report_max_file_bytes,
        max_chars=settings.report_max_total_chars,
        max_pdf_pages=settings.report_pdf_max_pages,
        max_pixels=settings.ocr_max_pixels,
        ocr_dpi=settings.ocr_dpi,
    )
    return ReportSourceService(
        java,
        parser,
        max_files=settings.report_max_files,
        max_total_bytes=settings.report_max_total_bytes,
        max_total_chars=settings.report_max_total_chars,
    )


def build_container(settings: Settings) -> Container:
    global _container
    java = JavaClient(settings)
    _container = Container(
        settings=settings,
        mongo=MongoStore(settings),
        vectors=VectorStore(settings),
        chat=ChatClient(settings),
        embeddings=EmbeddingClient(settings),
        java=java,
        report_source_service=build_report_source_service(settings, java),
    )
    return _container


def get_container() -> Container:
    if _container is None:
        raise RuntimeError("依赖容器尚未初始化")
    return _container


async def close_container() -> None:
    global _container
    if _container is not None:
        await _container.mongo.close()
        _container = None
