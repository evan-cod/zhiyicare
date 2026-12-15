from __future__ import annotations

import io
import unittest

import pymupdf
from docx import Document

from zhiyi_ai.parsers.docx import parse_docx
from zhiyi_ai.parsers.errors import DocumentParseError
from zhiyi_ai.parsers.pdf import parse_pdf, render_pdf_pages


class DocumentParserTest(unittest.TestCase):
    def test_parse_pdf_preserves_page_sources(self):
        content = self._pdf([
            "合成护理知识\n血压监测应当按机构流程记录。",
            "第二页\n示例指标 5.6 mmol/L，不代表医疗建议。",
        ])

        pages = parse_pdf(content)

        self.assertEqual([1, 2], [page.number for page in pages])
        self.assertIn("血压监测", pages[0].text)
        self.assertIn("5.6 mmol/L", pages[1].text)

    def test_pdf_keeps_blank_text_page_for_ocr(self):
        content = self._pdf([""])

        pages = parse_pdf(content)

        self.assertEqual("", pages[0].text)
        rendered = render_pdf_pages(content, [1])
        self.assertTrue(rendered[1].startswith(b"\x89PNG"))

    def test_pdf_rejects_page_overflow_and_fake_content(self):
        with self.assertRaises(DocumentParseError) as caught:
            parse_pdf(self._pdf(["第一页", "第二页"]), max_pages=1)
        self.assertEqual("DOCUMENT_TOO_MANY_PAGES", caught.exception.code)
        with self.assertRaises(DocumentParseError) as mismatch:
            parse_pdf(b"not-a-pdf")
        self.assertEqual("DOCUMENT_TYPE_MISMATCH", mismatch.exception.code)

    def test_docx_preserves_paragraph_and_table_order(self):
        document = Document()
        document.add_heading("合成护理知识", level=1)
        document.add_paragraph("仅用于自动化测试。")
        table = document.add_table(rows=1, cols=2)
        table.cell(0, 0).text = "血压监测"
        table.cell(0, 1).text = "按流程记录并复核"
        output = io.BytesIO()
        document.save(output)

        text = parse_docx(output.getvalue())

        self.assertLess(text.index("合成护理知识"), text.index("仅用于自动化测试"))
        self.assertIn("血压监测 | 按流程记录并复核", text)

    def test_docx_rejects_invalid_content_and_utf16_overflow(self):
        with self.assertRaises(DocumentParseError) as caught:
            parse_docx(b"not-a-docx")
        self.assertEqual("DOCUMENT_TYPE_MISMATCH", caught.exception.code)

        document = Document()
        document.add_paragraph("😀")
        output = io.BytesIO()
        document.save(output)
        with self.assertRaises(DocumentParseError) as overflow:
            parse_docx(output.getvalue(), max_chars=1)
        self.assertEqual("DOCUMENT_TEXT_TOO_LARGE", overflow.exception.code)

    @staticmethod
    def _pdf(lines: list[str]) -> bytes:
        document = pymupdf.open()
        for line in lines:
            page = document.new_page(width=595, height=842)
            if line:
                page.insert_text((72, 72), line, fontname="china-s", fontsize=14)
        return document.tobytes()


if __name__ == "__main__":
    unittest.main()
