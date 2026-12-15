from __future__ import annotations

import hashlib
import json
import unittest
from types import SimpleNamespace
from unittest.mock import patch

import httpx

from zhiyi_ai.infrastructure.http.java_client import JavaClient, JavaRejected, JavaUnavailable


class JavaReportFileTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self) -> None:
        self.client = JavaClient(SimpleNamespace(
            java_base_url="http://java.internal",
            java_service_token="synthetic-service-token",
            java_timeout_seconds=2,
            report_max_file_bytes=1024,
        ))

    def _patch_transport(self, handler):
        transport = httpx.MockTransport(handler)
        real_client = httpx.AsyncClient

        def factory(*args, **kwargs):
            self.assertFalse(kwargs.get("follow_redirects", False))
            return real_client(*args, transport=transport, **kwargs)

        return patch("zhiyi_ai.infrastructure.http.java_client.httpx.AsyncClient", new=factory)

    async def test_report_grant_then_content_uses_fixed_coordinates_and_verified_stream(self):
        content = b"synthetic report bytes"
        sha = hashlib.sha256(content).hexdigest()
        requests: list[httpx.Request] = []

        def handler(request: httpx.Request) -> httpx.Response:
            requests.append(request)
            if request.method == "POST":
                self.assertEqual(
                    "/internal/v1/ai/reports/9/input-revisions/3/files/31/grant", request.url.path)
                self.assertEqual({"attempt": 2, "idempotencyKey": "report:9:r3:a2"},
                                 json.loads(request.content))
                self.assertNotIn("X-File-Grant", request.headers)
                return httpx.Response(200, json={"data": {"grant": "opaque-report-grant"}})
            self.assertEqual(
                "/internal/v1/ai/reports/9/input-revisions/3/files/31/content", request.url.path)
            self.assertEqual("opaque-report-grant", request.headers["X-File-Grant"])
            self.assertEqual("synthetic-service-token", request.headers["X-Service-Token"])
            return httpx.Response(200, content=content, headers={"X-File-Sha256": sha})

        with self._patch_transport(handler):
            downloaded = await self.client.download_report_file(
                report_id=9, input_revision=3, attempt=2, idempotency_key="report:9:r3:a2",
                descriptor=self._descriptor(content),
            )

        self.assertEqual(content, downloaded)
        self.assertEqual(["POST", "GET"], [request.method for request in requests])
        self.assertTrue(all("opaque-report-grant" not in str(request.url) for request in requests))
        self.assertTrue(all(not request.url.query for request in requests))
        self.assertFalse(hasattr(self.client, "download_file"))

    async def test_report_response_header_actual_size_and_actual_digest_are_enforced(self):
        expected = b"expected"
        expected_sha = hashlib.sha256(expected).hexdigest()
        cases = [
            (expected, len(expected), "", "FILE_SHA256_MISSING"),
            (expected, len(expected), "0" * 64, "FILE_INTEGRITY_MISMATCH"),
            (b"tampered", len(expected), expected_sha, "FILE_INTEGRITY_MISMATCH"),
            (b"short", len(expected), expected_sha, "FILE_SIZE_MISMATCH"),
        ]
        for content, descriptor_size, response_sha, code in cases:
            with self.subTest(code=code, response_sha=response_sha, content=content):
                def handler(request: httpx.Request) -> httpx.Response:
                    if request.method == "POST":
                        return httpx.Response(200, json={"data": {"grant": "opaque-report-grant"}})
                    headers = {"X-File-Sha256": response_sha} if response_sha else {}
                    return httpx.Response(200, content=content, headers=headers)

                descriptor = self._descriptor(expected, size=descriptor_size)
                with self._patch_transport(handler):
                    with self.assertRaises(JavaRejected) as caught:
                        await self.client.download_report_file(
                            report_id=9, input_revision=3, attempt=2, idempotency_key="key",
                            descriptor=descriptor,
                        )
                self.assertEqual(code, caught.exception.code)

    async def test_report_stream_stops_at_descriptor_and_settings_limits(self):
        content = b"123456"
        sha = hashlib.sha256(content).hexdigest()

        def handler(request: httpx.Request) -> httpx.Response:
            if request.method == "POST":
                return httpx.Response(200, json={"data": {"grant": "opaque-report-grant"}})
            return httpx.Response(200, content=content, headers={"X-File-Sha256": sha})

        with self._patch_transport(handler):
            with self.assertRaises(JavaRejected) as descriptor_limit:
                await self.client.download_report_file(
                    report_id=9, input_revision=1, attempt=1, idempotency_key="key",
                    descriptor=self._descriptor(content, size=5),
                )
        self.assertEqual("FILE_SIZE_MISMATCH", descriptor_limit.exception.code)

        limited = JavaClient(SimpleNamespace(
            java_base_url="http://java.internal", java_service_token="token",
            java_timeout_seconds=2, report_max_file_bytes=4,
        ))
        with self._patch_transport(handler):
            with self.assertRaises(JavaRejected) as settings_limit:
                await limited.download_report_file(
                    report_id=9, input_revision=1, attempt=1, idempotency_key="key",
                    descriptor=self._descriptor(content),
                )
        self.assertEqual("DOCUMENT_TOO_LARGE", settings_limit.exception.code)

    async def test_report_redirect_permanent_and_temporary_failures_are_distinct(self):
        content = b"synthetic"
        sha = hashlib.sha256(content).hexdigest()

        def redirect(request: httpx.Request) -> httpx.Response:
            if request.method == "POST":
                return httpx.Response(200, json={"data": {"grant": "opaque-report-grant"}})
            return httpx.Response(302, headers={"Location": "https://example.invalid/private"})

        with self._patch_transport(redirect):
            with self.assertRaises(JavaRejected) as redirected:
                await self.client.download_report_file(
                    report_id=9, input_revision=1, attempt=1, idempotency_key="key",
                    descriptor=self._descriptor(content),
                )
        self.assertEqual("JAVA_REDIRECT_REJECTED", redirected.exception.code)

        def grant_rejected(request: httpx.Request) -> httpx.Response:
            return httpx.Response(404, json={"error": "private details"})

        with self._patch_transport(grant_rejected):
            with self.assertRaises(JavaRejected) as permanent:
                await self.client.download_report_file(
                    report_id=9, input_revision=1, attempt=1, idempotency_key="key",
                    descriptor=self._descriptor(content),
                )
        self.assertEqual(404, permanent.exception.status_code)

        def unavailable(request: httpx.Request) -> httpx.Response:
            if request.method == "POST":
                return httpx.Response(200, json={"data": {"grant": "opaque-report-grant"}})
            return httpx.Response(503, json={"error": "down"}, headers={"X-File-Sha256": sha})

        with self._patch_transport(unavailable):
            with self.assertRaises(JavaUnavailable) as temporary:
                await self.client.download_report_file(
                    report_id=9, input_revision=1, attempt=1, idempotency_key="key",
                    descriptor=self._descriptor(content),
                )
        self.assertNotIsInstance(temporary.exception, JavaRejected)

        def network(request: httpx.Request) -> httpx.Response:
            if request.method == "POST":
                return httpx.Response(200, json={"data": {"grant": "opaque-report-grant"}})
            raise httpx.ReadTimeout("synthetic timeout", request=request)

        with self._patch_transport(network):
            with self.assertRaises(JavaUnavailable) as outage:
                await self.client.download_report_file(
                    report_id=9, input_revision=1, attempt=1, idempotency_key="key",
                    descriptor=self._descriptor(content),
                )
        self.assertNotIsInstance(outage.exception, JavaRejected)

    @staticmethod
    def _descriptor(content: bytes, *, size: int | None = None) -> dict:
        return {
            "fileId": "31", "originalName": "synthetic.txt", "contentType": "text/plain",
            "sizeBytes": len(content) if size is None else size,
            "sha256": hashlib.sha256(content).hexdigest(),
        }


if __name__ == "__main__":
    unittest.main()
