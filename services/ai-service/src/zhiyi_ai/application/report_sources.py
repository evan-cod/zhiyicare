from __future__ import annotations

import json
from dataclasses import dataclass, field
from typing import Literal

from zhiyi_ai.infrastructure.http.java_client import JavaRejected, JavaUnavailable
from zhiyi_ai.parsers.document import DocumentParser
from zhiyi_ai.parsers.models import FileDescriptor, ParsedDocument, ParseWarning
from zhiyi_ai.parsers.ocr import OcrWorkerError


@dataclass(slots=True)
class ReportSources:
    status: Literal["READY", "NEEDS_INPUT", "FAILED"]
    context: str = ""
    warnings: list[ParseWarning] = field(default_factory=list)
    source_references: list[dict] = field(default_factory=list)
    documents: list[ParsedDocument] = field(default_factory=list)

    @property
    def complete(self) -> bool:
        return self.status == "READY"


class ReportSourceService:
    def __init__(
        self,
        java,
        parser: DocumentParser,
        *,
        max_files: int = 10,
        max_total_bytes: int = 60 * 1024 * 1024,
        max_total_chars: int = 60_000,
    ) -> None:
        self.java = java
        self.parser = parser
        self.max_files = max_files
        self.max_total_bytes = max_total_bytes
        self.max_total_chars = max_total_chars

    async def extract(
        self,
        *,
        report_id: int | str,
        input_revision: int,
        attempt: int,
        idempotency_key: str,
        files: list[dict],
        legacy_file_ids: list | None,
        manual_text: str,
        metrics: list[dict],
    ) -> ReportSources:
        if len(files) > self.max_files:
            return self._failed("TOO_MANY_FILES", f"单份报告最多 {self.max_files} 个附件", "NEEDS_INPUT")
        if not files and legacy_file_ids:
            return self._failed(
                "ATTACHMENTS_REQUIRE_REGISTRATION",
                "旧作业缺少附件描述符，必须重新提交后才能安全读取",
                "NEEDS_INPUT",
            )
        descriptors = [FileDescriptor.from_dict(value) for value in files]
        if len({item.file_id for item in descriptors}) != len(descriptors):
            return self._failed("DUPLICATE_FILE", "附件列表不能包含重复文件", "NEEDS_INPUT")
        if sum(item.size_bytes for item in descriptors) > self.max_total_bytes:
            return self._failed("TOTAL_FILE_SIZE_EXCEEDED", "报告附件总大小超过限制", "NEEDS_INPUT")

        documents = []
        for descriptor in descriptors:
            try:
                content = await self.java.download_report_file(
                    report_id=report_id,
                    input_revision=input_revision,
                    attempt=attempt,
                    idempotency_key=idempotency_key,
                    descriptor=descriptor,
                )
            except JavaRejected as exc:
                documents.append(ParsedDocument(
                    descriptor=descriptor,
                    warnings=[ParseWarning(
                        code=exc.code,
                        severity="BLOCKING",
                        message="附件授权或完整性校验失败，请重新提交",
                        source_ref=descriptor.file_id,
                    )],
                    failure_status="FAILED",
                ))
                continue
            except JavaUnavailable:
                # 网络、超时和 5xx 必须交给作业状态机做有界重试。
                raise
            except Exception:
                documents.append(ParsedDocument(
                    descriptor=descriptor,
                    warnings=[ParseWarning(
                        code="SOURCE_DOWNLOAD_FAILED",
                        severity="BLOCKING",
                        message="附件授权下载失败，请重新提交或稍后重试",
                        source_ref=descriptor.file_id,
                    )],
                    failure_status="FAILED",
                ))
                continue
            document = await self.parser.parse(descriptor, content)
            if document.failure_status == "FAILED":
                # DocumentParser 将 OCR 异常投影为文档结果；恢复类型供作业层重试。
                warning = next((item for item in document.warnings
                                if item.severity == "BLOCKING"), None)
                if warning is not None:
                    raise OcrWorkerError(warning.code, warning.message)
            documents.append(document)

        warnings = [warning for document in documents for warning in document.warnings]
        references = [document.source_reference.to_dict() for document in documents]
        status = self._status(documents)
        context = self._context(manual_text, metrics, documents) if status == "READY" else ""
        if status == "READY" and not context.strip():
            status = "NEEDS_INPUT"
            warnings.append(ParseWarning(
                code="REPORT_INPUT_EMPTY", severity="BLOCKING", message="报告没有可分析的内容"))
        if self._chars(context) > self.max_total_chars:
            status = "NEEDS_INPUT"
            context = ""
            warnings.append(ParseWarning(
                code="CONTEXT_TOO_LARGE", severity="BLOCKING",
                message="报告总内容超过分析上限，请拆分后提交"))
        return ReportSources(status=status, context=context, warnings=warnings,
                             source_references=references, documents=documents)

    @staticmethod
    def _context(manual_text: str, metrics: list[dict], documents: list[ParsedDocument]) -> str:
        sections = []
        if manual_text and manual_text.strip():
            sections.append("【手工输入】\n" + manual_text.strip())
        if metrics:
            sections.append("【手工指标】\n" + json.dumps(
                metrics, ensure_ascii=False, separators=(",", ":")))
        sections.extend(document.text for document in documents if document.text.strip())
        return "\n\n".join(sections)

    @staticmethod
    def _status(documents: list[ParsedDocument]) -> str:
        if any(document.failure_status == "FAILED" for document in documents):
            return "FAILED"
        if any(not document.complete for document in documents):
            return "NEEDS_INPUT"
        return "READY"

    @staticmethod
    def _chars(text: str) -> int:
        return len(text.encode("utf-16-le")) // 2

    @staticmethod
    def _failed(code: str, message: str, status: str) -> ReportSources:
        return ReportSources(status=status, warnings=[ParseWarning(
            code=code, severity="BLOCKING", message=message)])
