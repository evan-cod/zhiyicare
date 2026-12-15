from __future__ import annotations

import io
import zipfile
from collections.abc import Iterator

from docx import Document
from docx.document import Document as DocumentType
from docx.oxml.table import CT_Tbl
from docx.oxml.text.paragraph import CT_P
from docx.table import Table
from docx.text.paragraph import Paragraph

from zhiyi_ai.parsers.errors import DocumentParseError


def parse_docx(
    content: bytes,
    *,
    max_chars: int = 200_000,
    max_uncompressed_bytes: int = 50 * 1024 * 1024,
) -> str:
    """抽取主文档段落与表格；图片、文本框和旧 .doc 不在首版范围内。"""
    if not content.startswith(b"PK\x03\x04"):
        raise DocumentParseError("DOCUMENT_TYPE_MISMATCH", "文件内容不是有效的 DOCX")
    try:
        with zipfile.ZipFile(io.BytesIO(content)) as archive:
            infos = archive.infolist()
            if any(info.flag_bits & 0x1 for info in infos):
                raise DocumentParseError("DOCUMENT_ENCRYPTED", "加密 DOCX 无法读取，请上传未加密版本")
            if sum(info.file_size for info in infos) > max_uncompressed_bytes:
                raise DocumentParseError("DOCUMENT_UNPACK_EXCEEDED", "DOCX 解压后的内容过大")
            archive.getinfo("word/document.xml")
        document = Document(io.BytesIO(content))
        blocks = [text for text in _iter_text(document) if text]
    except DocumentParseError:
        raise
    except KeyError as exc:
        raise DocumentParseError("DOCUMENT_UNREADABLE", "DOCX 缺少有效正文或已损坏") from exc
    except Exception as exc:
        raise DocumentParseError("DOCUMENT_UNREADABLE", "DOCX 已损坏或无法读取，请上传修正版") from exc

    total = sum(len(text.encode("utf-16-le")) // 2 for text in blocks)
    if total > max_chars:
        raise DocumentParseError("DOCUMENT_TEXT_TOO_LARGE", f"抽取正文不能超过 {max_chars} 个字符")
    text = "\n\n".join(blocks).strip()
    if not text:
        raise DocumentParseError("DOCUMENT_EMPTY", "DOCX 没有可抽取的正文；图片内容请转为文字后上传")
    return text


def _iter_text(document: DocumentType) -> Iterator[str]:
    for child in document.element.body.iterchildren():
        if isinstance(child, CT_P):
            text = Paragraph(child, document).text.strip()
            if text:
                yield text
        elif isinstance(child, CT_Tbl):
            table = Table(child, document)
            for row in table.rows:
                cells = [cell.text.strip() for cell in row.cells]
                if any(cells):
                    yield " | ".join(cells)
