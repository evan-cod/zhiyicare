from __future__ import annotations

from dataclasses import dataclass
from typing import Iterable

import pymupdf

from zhiyi_ai.parsers.errors import DocumentParseError


@dataclass(frozen=True, slots=True)
class PdfPage:
    number: int
    text: str


def parse_pdf(content: bytes, *, max_pages: int = 30, max_chars: int = 200_000) -> list[PdfPage]:
    if not content.startswith(b"%PDF-"):
        raise DocumentParseError("DOCUMENT_TYPE_MISMATCH", "文件内容不是有效的 PDF")
    try:
        with pymupdf.open(stream=content, filetype="pdf") as document:
            _validate_document(document, max_pages)
            pages = [PdfPage(number=index + 1, text=page.get_text("text", sort=True).strip())
                     for index, page in enumerate(document)]
    except DocumentParseError:
        raise
    except Exception as exc:
        raise DocumentParseError("DOCUMENT_UNREADABLE", "PDF 已损坏或无法读取，请上传修正版") from exc
    _validate_characters((page.text for page in pages), max_chars)
    return pages


def render_pdf_pages(
    content: bytes,
    page_numbers: Iterable[int],
    *,
    max_pages: int = 30,
    dpi: int = 180,
    max_pixels: int = 20_000_000,
) -> dict[int, bytes]:
    """只渲染需要 OCR 的页，PNG 字节交给受控 OCR 进程。"""
    if not 72 <= dpi <= 240:
        raise ValueError("dpi must be between 72 and 240")
    requested = tuple(dict.fromkeys(page_numbers))
    if not content.startswith(b"%PDF-"):
        raise DocumentParseError("DOCUMENT_TYPE_MISMATCH", "文件内容不是有效的 PDF")
    try:
        with pymupdf.open(stream=content, filetype="pdf") as document:
            _validate_document(document, max_pages)
            rendered: dict[int, bytes] = {}
            for number in requested:
                if number < 1 or number > document.page_count:
                    raise DocumentParseError("DOCUMENT_PAGE_INVALID", "PDF 页码超出范围")
                page = document[number - 1]
                scale = dpi / 72
                pixels = int(page.rect.width * scale) * int(page.rect.height * scale)
                if pixels > max_pixels:
                    raise DocumentParseError("DOCUMENT_PIXELS_EXCEEDED", "PDF 页面尺寸过大，无法安全识别")
                pixmap = page.get_pixmap(matrix=pymupdf.Matrix(scale, scale), alpha=False)
                rendered[number] = pixmap.tobytes("png")
            return rendered
    except DocumentParseError:
        raise
    except Exception as exc:
        raise DocumentParseError("DOCUMENT_UNREADABLE", "PDF 页面渲染失败，请上传修正版") from exc


def _validate_document(document: pymupdf.Document, max_pages: int) -> None:
    if document.needs_pass:
        raise DocumentParseError("DOCUMENT_ENCRYPTED", "加密 PDF 无法读取，请上传未加密版本")
    if document.page_count < 1:
        raise DocumentParseError("DOCUMENT_EMPTY", "PDF 没有页面")
    if document.page_count > max_pages:
        raise DocumentParseError("DOCUMENT_TOO_MANY_PAGES", f"PDF 不能超过 {max_pages} 页")


def _validate_characters(texts: Iterable[str], max_chars: int) -> None:
    total = sum(len(text.encode("utf-16-le")) // 2 for text in texts)
    if total > max_chars:
        raise DocumentParseError("DOCUMENT_TEXT_TOO_LARGE", f"抽取正文不能超过 {max_chars} 个字符")
