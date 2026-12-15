from __future__ import annotations

import hashlib
import unittest
from dataclasses import replace
from pathlib import Path

import pymupdf

from zhiyi_ai.parsers.document import DocumentParser
from zhiyi_ai.parsers.models import FileDescriptor
from zhiyi_ai.parsers.ocr import OcrLine, OcrPage, OcrWorkerError


class FakeOcr:
    def __init__(self, score=0.95, error=None):
        self.score = score
        self.error = error
        self.calls = []

    async def recognize(self, images):
        self.calls.append(images)
        if self.error:
            raise self.error
        return [OcrPage(source_ref=str(ref), lines=(
            OcrLine(text="血压 120/80 mmHg", score=self.score),
            OcrLine(text="血糖 5.6 mmol/L", score=self.score),
        )) for ref in images]


class DocumentQualityGateTest(unittest.IsolatedAsyncioTestCase):
    fixtures = Path(__file__).parents[1] / "fixtures"

    async def test_text_pdf_does_not_call_ocr(self):
        content = self._pdf(["这是用于自动化测试的合成护理知识正文，包含足够的文字。"])
        ocr = FakeOcr(error=AssertionError("OCR should not be called"))

        result = await DocumentParser(ocr).parse(*self._file("knowledge.pdf", content))

        self.assertTrue(result.complete)
        self.assertEqual("TEXT_LAYER", result.pages[0].method)
        self.assertEqual([], ocr.calls)

    async def test_scanned_pdf_uses_page_ocr_and_real_scores(self):
        content = (self.fixtures / "synthetic-scanned-report.pdf").read_bytes()
        ocr = FakeOcr(score=0.91)

        result = await DocumentParser(ocr).parse(*self._file("scan.pdf", content, "application/pdf"))

        self.assertTrue(result.complete)
        self.assertEqual("OCR", result.pages[0].method)
        self.assertEqual(0.91, result.pages[0].confidence)
        self.assertIn("120/80", result.text)
        self.assertEqual("COMPLETE", result.source_reference.status)
        self.assertIn("fileId", result.source_reference.to_dict())

    async def test_low_confidence_line_blocks_success(self):
        content = (self.fixtures / "synthetic-scanned-report.pdf").read_bytes()

        result = await DocumentParser(FakeOcr(score=0.2)).parse(
            *self._file("scan.pdf", content, "application/pdf"))

        self.assertFalse(result.complete)
        self.assertEqual("NEEDS_INPUT", result.failure_status)
        self.assertEqual("OCR_LOW_CONFIDENCE", result.warnings[0].code)
        self.assertEqual("INCOMPLETE", result.source_reference.status)

    async def test_ocr_timeout_is_failed_not_success(self):
        content = (self.fixtures / "synthetic-scanned-report.pdf").read_bytes()
        error = OcrWorkerError("OCR_TIMEOUT", "synthetic timeout")

        result = await DocumentParser(FakeOcr(error=error)).parse(
            *self._file("scan.pdf", content, "application/pdf"))

        self.assertEqual("FAILED", result.failure_status)
        self.assertEqual("OCR_TIMEOUT", result.warnings[0].code)

    async def test_digest_mismatch_and_corrupt_file_are_need_input(self):
        descriptor, content = self._file("scan.pdf", b"not-a-pdf", "application/pdf")
        result = await DocumentParser(FakeOcr()).parse(descriptor, content)
        self.assertEqual("NEEDS_INPUT", result.failure_status)
        self.assertEqual("DOCUMENT_TYPE_MISMATCH", result.warnings[0].code)

        descriptor, content = self._file("scan.pdf", b"%PDF-invalid", "application/pdf")
        descriptor = replace(descriptor, sha256="0" * 64)
        result = await DocumentParser(FakeOcr()).parse(descriptor, content)
        self.assertEqual("DOCUMENT_DIGEST_MISMATCH", result.warnings[0].code)

    @staticmethod
    def _file(name, content, content_type="application/pdf"):
        descriptor = FileDescriptor(
            file_id="file-1",
            original_name=name,
            content_type=content_type,
            size_bytes=len(content),
            sha256=hashlib.sha256(content).hexdigest(),
        )
        return descriptor, content

    @staticmethod
    def _pdf(lines):
        document = pymupdf.open()
        for line in lines:
            page = document.new_page(width=595, height=842)
            page.insert_text((72, 72), line, fontname="china-s", fontsize=14)
        return document.tobytes()


if __name__ == "__main__":
    unittest.main()
