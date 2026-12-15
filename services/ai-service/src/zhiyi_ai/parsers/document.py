from __future__ import annotations

import hashlib
import io
from pathlib import Path

from PIL import Image

from zhiyi_ai.infrastructure.ocr.subprocess_parser import SubprocessOcr
from zhiyi_ai.parsers.errors import DocumentParseError
from zhiyi_ai.parsers.models import FileDescriptor, PageExtraction, ParsedDocument, ParseWarning
from zhiyi_ai.parsers.ocr import OcrWorkerError
from zhiyi_ai.parsers.pdf import parse_pdf, render_pdf_pages
from zhiyi_ai.parsers.plain import extract_text


class DocumentParser:
    def __init__(
        self,
        ocr: SubprocessOcr,
        *,
        allow_ocr: bool = True,
        min_ocr_confidence: float = 0.55,
        max_file_bytes: int = 20 * 1024 * 1024,
        max_chars: int = 60_000,
        max_pdf_pages: int = 30,
        max_pixels: int = 20_000_000,
        ocr_dpi: int = 180,
    ) -> None:
        self.ocr = ocr
        self.allow_ocr = allow_ocr
        self.min_ocr_confidence = min_ocr_confidence
        self.max_file_bytes = max_file_bytes
        self.max_chars = max_chars
        self.max_pdf_pages = max_pdf_pages
        self.max_pixels = max_pixels
        self.ocr_dpi = ocr_dpi

    async def parse(self, descriptor: FileDescriptor, content: bytes) -> ParsedDocument:
        try:
            self._validate_envelope(descriptor, content)
            extension = Path(descriptor.original_name).suffix.lower()
            if extension == ".pdf" and descriptor.content_type == "application/pdf":
                return await self._parse_pdf(descriptor, content)
            if extension == ".txt" and descriptor.content_type in (
                    "text/plain", "application/octet-stream"):
                return self._parse_plain(descriptor, content)
            if extension == ".png" and descriptor.content_type == "image/png":
                self._validate_image(content, "PNG")
                return await self._parse_image(descriptor, content)
            if extension in (".jpg", ".jpeg") and descriptor.content_type == "image/jpeg":
                self._validate_image(content, "JPEG")
                return await self._parse_image(descriptor, content)
            raise DocumentParseError("DOCUMENT_TYPE_UNSUPPORTED", "报告附件仅支持 PDF、PNG、JPEG 和 TXT")
        except DocumentParseError as exc:
            return self._failure(descriptor, exc.code, exc.message, "NEEDS_INPUT")
        except OcrWorkerError as exc:
            status = "FAILED" if exc.retryable else "NEEDS_INPUT"
            return self._failure(descriptor, exc.code, exc.message, status)

    def _validate_envelope(self, descriptor: FileDescriptor, content: bytes) -> None:
        if not descriptor.file_id or len(descriptor.sha256) != 64:
            raise DocumentParseError("DOCUMENT_DIGEST_REQUIRED", "附件缺少完整性摘要")
        if not content or len(content) > self.max_file_bytes:
            raise DocumentParseError("DOCUMENT_SIZE_EXCEEDED", "附件为空或超过大小限制")
        if descriptor.size_bytes != len(content):
            raise DocumentParseError("DOCUMENT_SIZE_MISMATCH", "附件实际大小与登记信息不一致")
        if hashlib.sha256(content).hexdigest() != descriptor.sha256:
            raise DocumentParseError("DOCUMENT_DIGEST_MISMATCH", "附件内容摘要与登记信息不一致")

    def _parse_plain(self, descriptor: FileDescriptor, content: bytes) -> ParsedDocument:
        if b"\x00" in content:
            raise DocumentParseError("DOCUMENT_TYPE_MISMATCH", "文本附件包含二进制内容")
        try:
            text = extract_text(content, descriptor.original_name).strip()
        except ValueError as exc:
            raise DocumentParseError("DOCUMENT_UNREADABLE", "文本附件无法按 UTF-8 或 GB18030 解码") from exc
        if not text:
            raise DocumentParseError("DOCUMENT_EMPTY", "文本附件没有可读内容")
        self._validate_chars(text)
        page = PageExtraction(page=1, method="PLAIN", char_count=self._chars(text))
        return ParsedDocument(descriptor=descriptor, text=text, pages=(page,))

    async def _parse_pdf(self, descriptor: FileDescriptor, content: bytes) -> ParsedDocument:
        source_pages = parse_pdf(content, max_pages=self.max_pdf_pages, max_chars=self.max_chars)
        ocr_numbers = [page.number for page in source_pages if self._chars(page.text) < 20]
        if ocr_numbers and not self.allow_ocr:
            raise DocumentParseError("PDF_TEXT_EMPTY", "PDF 没有完整文本层，请上传文字版或粘贴正文")
        images = render_pdf_pages(
            content, ocr_numbers, max_pages=self.max_pdf_pages,
            dpi=self.ocr_dpi, max_pixels=self.max_pixels) if ocr_numbers else {}
        recognized = {page.source_ref: page for page in await self.ocr.recognize(images)} if images else {}
        texts = []
        extractions = []
        warnings = []
        failure_status = None
        for source in source_pages:
            text = source.text
            method = "TEXT_LAYER"
            confidence = None
            if source.number in ocr_numbers:
                method = "OCR"
                page = recognized[str(source.number)]
                text = page.text.strip()
                scores = [line.score for line in page.lines if line.score is not None]
                confidence = min(scores) if scores else None
                if not text:
                    failure_status = "NEEDS_INPUT"
                    warnings.append(self._warning(descriptor, "OCR_EMPTY", "扫描页没有识别出文字", source.number))
                elif any(line.score is None or line.score < self.min_ocr_confidence for line in page.lines):
                    failure_status = "NEEDS_INPUT"
                    warnings.append(self._warning(
                        descriptor, "OCR_LOW_CONFIDENCE", "部分文字识别置信度不足，请上传更清晰的版本", source.number))
            self._validate_chars(text)
            texts.append(f"【附件 {descriptor.original_name} 第 {source.number} 页】\n{text}")
            extractions.append(PageExtraction(
                page=source.number, method=method,
                char_count=self._chars(text), confidence=confidence))
        text = "\n\n".join(texts).strip()
        if not text:
            raise DocumentParseError("DOCUMENT_EMPTY", "PDF 没有可读取的文字")
        self._validate_chars(text)
        return ParsedDocument(descriptor=descriptor, text=text, pages=tuple(extractions),
                              warnings=warnings, failure_status=failure_status)

    async def _parse_image(self, descriptor: FileDescriptor, content: bytes) -> ParsedDocument:
        if not self.allow_ocr:
            raise DocumentParseError("OCR_NOT_CONFIGURED", "图片文字识别未启用")
        page = (await self.ocr.recognize({descriptor.file_id: content}))[0]
        text = page.text.strip()
        if not text:
            return self._failure(descriptor, "OCR_EMPTY", "图片没有识别出文字", "NEEDS_INPUT")
        self._validate_chars(text)
        scores = [line.score for line in page.lines if line.score is not None]
        confidence = min(scores) if scores else None
        warnings = []
        failure_status = None
        if any(line.score is None or line.score < self.min_ocr_confidence for line in page.lines):
            failure_status = "NEEDS_INPUT"
            warnings.append(self._warning(descriptor, "OCR_LOW_CONFIDENCE", "部分文字识别置信度不足"))
        extraction = PageExtraction(page=1, method="OCR", char_count=self._chars(text), confidence=confidence)
        return ParsedDocument(descriptor=descriptor, text=text, pages=(extraction,),
                              warnings=warnings, failure_status=failure_status)

    def _validate_image(self, content: bytes, expected: str) -> None:
        try:
            with Image.open(io.BytesIO(content)) as image:
                if image.format != expected:
                    raise DocumentParseError("DOCUMENT_TYPE_MISMATCH", "图片真实格式与扩展名不一致")
                if image.width * image.height > self.max_pixels:
                    raise DocumentParseError("DOCUMENT_PIXELS_EXCEEDED", "图片像素超过安全限制")
                image.verify()
        except DocumentParseError:
            raise
        except Exception as exc:
            raise DocumentParseError("DOCUMENT_UNREADABLE", "图片已损坏或无法读取") from exc

    def _validate_chars(self, text: str) -> None:
        if self._chars(text) > self.max_chars:
            raise DocumentParseError("DOCUMENT_TEXT_TOO_LARGE", "抽取正文超过分析上限，请拆分后提交")

    @staticmethod
    def _chars(text: str) -> int:
        return len(text.encode("utf-16-le")) // 2

    @staticmethod
    def _warning(descriptor: FileDescriptor, code: str, message: str, page: int | None = None) -> ParseWarning:
        source_ref = descriptor.file_id if page is None else f"{descriptor.file_id}:{page}"
        return ParseWarning(code=code, severity="BLOCKING", message=message, source_ref=source_ref)

    def _failure(self, descriptor: FileDescriptor, code: str, message: str,
                 status: str) -> ParsedDocument:
        return ParsedDocument(
            descriptor=descriptor,
            warnings=[self._warning(descriptor, code, message)],
            failure_status=status,
        )
