from __future__ import annotations

import hashlib
import unittest
from types import SimpleNamespace

from zhiyi_ai.application.dependencies import build_report_source_service
from zhiyi_ai.application.report_sources import ReportSourceService
from zhiyi_ai.infrastructure.http.java_client import JavaUnavailable
from zhiyi_ai.parsers.document import DocumentParser
from zhiyi_ai.parsers.models import ParsedDocument, ParseWarning
from zhiyi_ai.parsers.ocr import OcrWorkerError


class FakeOcr:
    async def recognize(self, images):
        raise AssertionError("text fixtures must not invoke OCR")


class FakeJava:
    def __init__(self, files, fail_ids=()):
        self.files = files
        self.fail_ids = set(fail_ids)
        self.calls = []

    async def download_report_file(self, **kwargs):
        descriptor = kwargs["descriptor"]
        self.calls.append(descriptor.file_id)
        if descriptor.file_id in self.fail_ids:
            raise RuntimeError("synthetic outage")
        return self.files[descriptor.file_id]


class ReportSourceServiceTest(unittest.IsolatedAsyncioTestCase):
    def test_dependency_factory_maps_ocr_and_report_limits(self):
        settings = SimpleNamespace(
            ocr_timeout_seconds=17, ocr_enabled=False, ocr_min_confidence=0.73,
            report_max_file_bytes=1234, report_max_total_chars=4567,
            report_pdf_max_pages=8, ocr_max_pixels=9999, ocr_dpi=144,
            report_max_files=4, report_max_total_bytes=5678,
        )
        service = build_report_source_service(settings, SimpleNamespace())
        self.assertEqual(17, service.parser.ocr.timeout_seconds)
        self.assertFalse(service.parser.allow_ocr)
        self.assertEqual(0.73, service.parser.min_ocr_confidence)
        self.assertEqual(1234, service.parser.max_file_bytes)
        self.assertEqual(4567, service.parser.max_chars)
        self.assertEqual(8, service.parser.max_pdf_pages)
        self.assertEqual(9999, service.parser.max_pixels)
        self.assertEqual(144, service.parser.ocr_dpi)
        self.assertEqual(4, service.max_files)
        self.assertEqual(5678, service.max_total_bytes)
        self.assertEqual(4567, service.max_total_chars)

    async def test_all_sources_complete_builds_untruncated_context(self):
        content = "收缩压 120 mmHg，仅为合成测试。".encode()
        service = self._service({"1": content})

        result = await service.extract(
            report_id=9, input_revision=2, attempt=1, idempotency_key="report:9:r2:a1",
            files=[self._descriptor("1", "reading.txt", content, "text/plain")],
            legacy_file_ids=[], manual_text="手工补充", metrics=[{"name": "血压", "rawValue": "120/80"}],
        )

        self.assertEqual("READY", result.status)
        self.assertIn("手工补充", result.context)
        self.assertIn("120/80", result.context)
        self.assertIn("收缩压 120", result.context)
        self.assertEqual("COMPLETE", result.source_references[0]["status"])

    async def test_one_unreadable_attachment_blocks_mixed_input(self):
        good = b"synthetic text"
        bad = b"not-a-pdf"
        service = self._service({"1": good, "2": bad})

        result = await service.extract(
            report_id=9, input_revision=1, attempt=1, idempotency_key="key",
            files=[self._descriptor("1", "good.txt", good, "text/plain"),
                   self._descriptor("2", "bad.pdf", bad)],
            legacy_file_ids=[], manual_text="其他文字不能掩盖坏附件", metrics=[],
        )

        self.assertEqual("NEEDS_INPUT", result.status)
        self.assertEqual("", result.context)
        self.assertEqual("DOCUMENT_TYPE_MISMATCH", result.warnings[0].code)
        self.assertEqual("INCOMPLETE", result.source_references[1]["status"])

    async def test_download_failure_is_failed_and_does_not_call_parser(self):
        content = b"synthetic"
        service = self._service({"1": content}, fail_ids={"1"})

        result = await service.extract(
            report_id=9, input_revision=1, attempt=1, idempotency_key="key",
            files=[self._descriptor("1", "good.txt", content, "text/plain")],
            legacy_file_ids=[], manual_text="", metrics=[],
        )

        self.assertEqual("FAILED", result.status)
        self.assertEqual("SOURCE_DOWNLOAD_FAILED", result.warnings[0].code)

    async def test_temporary_download_failure_remains_typed_for_job_retry(self):
        class TemporaryJava(FakeJava):
            async def download_report_file(self, **kwargs):
                raise JavaUnavailable("synthetic temporary download outage")

        content = b"synthetic"
        service = ReportSourceService(TemporaryJava({"1": content}), DocumentParser(FakeOcr()))
        with self.assertRaises(JavaUnavailable):
            await service.extract(
                report_id=9, input_revision=1, attempt=1, idempotency_key="key",
                files=[self._descriptor("1", "good.txt", content, "text/plain")],
                legacy_file_ids=[], manual_text="", metrics=[],
            )

    async def test_retryable_ocr_failure_is_not_swallowed_into_terminal_sources(self):
        class FailedOcrParser:
            async def parse(self, descriptor, content):
                return ParsedDocument(
                    descriptor=descriptor,
                    warnings=[ParseWarning(code="OCR_TIMEOUT", severity="BLOCKING",
                                           message="synthetic OCR timeout", source_ref=descriptor.file_id)],
                    failure_status="FAILED",
                )

        content = b"synthetic"
        service = ReportSourceService(FakeJava({"1": content}), FailedOcrParser())
        with self.assertRaises(OcrWorkerError) as caught:
            await service.extract(
                report_id=9, input_revision=1, attempt=1, idempotency_key="key",
                files=[self._descriptor("1", "scan.png", content, "image/png")],
                legacy_file_ids=[], manual_text="", metrics=[],
            )
        self.assertEqual("OCR_TIMEOUT", caught.exception.code)
        self.assertTrue(caught.exception.retryable)

    async def test_legacy_file_ids_cannot_be_silently_ignored(self):
        service = self._service({})
        result = await service.extract(
            report_id=9, input_revision=1, attempt=1, idempotency_key="key",
            files=[], legacy_file_ids=[1], manual_text="手工文字", metrics=[],
        )
        self.assertEqual("ATTACHMENTS_REQUIRE_REGISTRATION", result.warnings[0].code)
        self.assertEqual([], service.java.calls)

    async def test_total_context_limit_is_not_silent_truncation(self):
        service = self._service({}, max_total_chars=4)
        result = await service.extract(
            report_id=9, input_revision=1, attempt=1, idempotency_key="key",
            files=[], legacy_file_ids=[], manual_text="超过上限", metrics=[],
        )
        self.assertEqual("NEEDS_INPUT", result.status)
        self.assertEqual("CONTEXT_TOO_LARGE", result.warnings[0].code)
        self.assertEqual("", result.context)

    def _service(self, files, fail_ids=(), max_total_chars=60_000):
        return ReportSourceService(
            FakeJava(files, fail_ids), DocumentParser(FakeOcr()), max_total_chars=max_total_chars)

    @staticmethod
    def _descriptor(file_id, name, content, content_type="application/pdf"):
        return {
            "fileId": file_id,
            "originalName": name,
            "contentType": content_type,
            "sizeBytes": len(content),
            "sha256": hashlib.sha256(content).hexdigest(),
        }


if __name__ == "__main__":
    unittest.main()
