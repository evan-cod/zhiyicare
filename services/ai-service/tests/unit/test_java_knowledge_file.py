from __future__ import annotations

import hashlib
import unittest
from types import SimpleNamespace
from unittest.mock import patch

import httpx

from zhiyi_ai.infrastructure.http.java_client import JavaClient, JavaRejected, JavaUnavailable


class JavaKnowledgeFileTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self) -> None:
        self.client = JavaClient(SimpleNamespace(
            java_base_url="http://java.internal",
            java_service_token="synthetic-service-token",
            java_timeout_seconds=2,
        ))

    def _patch_transport(self, handler):
        transport = httpx.MockTransport(handler)
        real_client = httpx.AsyncClient

        def factory(*args, **kwargs):
            return real_client(*args, transport=transport, **kwargs)

        return patch("zhiyi_ai.infrastructure.http.java_client.httpx.AsyncClient", new=factory)

    async def test_fixed_grant_and_content_paths_return_verified_bytes(self):
        content = b"synthetic knowledge bytes"
        sha = hashlib.sha256(content).hexdigest()
        requests: list[httpx.Request] = []

        def handler(request: httpx.Request) -> httpx.Response:
            requests.append(request)
            if request.url.path.endswith("/file-grant"):
                return httpx.Response(200, json={"data": {"grant": "opaque-grant"}})
            self.assertEqual("/internal/v1/ai/knowledge/versions/10/file/content", request.url.path)
            self.assertEqual("opaque-grant", request.headers["X-File-Grant"])
            return httpx.Response(200, content=content, headers={"X-File-Sha256": sha})

        with self._patch_transport(handler):
            grant = await self.client.knowledge_file_grant(10)
            downloaded = await self.client.download_knowledge_file(
                10, file_id=30, sha256=sha, size_bytes=len(content), grant=grant
            )

        self.assertEqual(content, downloaded)
        self.assertEqual(2, len(requests))
        self.assertTrue(all("opaque-grant" not in str(request.url) for request in requests))
        self.assertTrue(all(not request.url.query for request in requests))

    async def test_actual_digest_and_response_header_must_match_descriptor(self):
        expected = hashlib.sha256(b"expected").hexdigest()
        for response_content, response_sha, expected_code in [
            (b"tampered", expected, "FILE_INTEGRITY_MISMATCH"),
            (b"expected", "0" * 64, "FILE_INTEGRITY_MISMATCH"),
            (b"expected", "", "FILE_SHA256_MISSING"),
        ]:
            with self.subTest(expected_code=expected_code, response_sha=response_sha):
                def handler(request: httpx.Request) -> httpx.Response:
                    headers = {"X-File-Sha256": response_sha} if response_sha else {}
                    return httpx.Response(200, content=response_content, headers=headers)

                with self._patch_transport(handler):
                    with self.assertRaises(JavaRejected) as caught:
                        await self.client.download_knowledge_file(
                            10, file_id=30, sha256=expected, grant="opaque-grant"
                        )
                self.assertEqual(expected_code, caught.exception.code)

    async def test_stream_rejects_twenty_mib_plus_one(self):
        content = b"x" * (20 * 1024 * 1024 + 1)
        sha = hashlib.sha256(content).hexdigest()

        def handler(request: httpx.Request) -> httpx.Response:
            return httpx.Response(200, content=content, headers={"X-File-Sha256": sha})

        with self._patch_transport(handler):
            with self.assertRaises(JavaRejected) as caught:
                await self.client.download_knowledge_file(
                    10, file_id=30, sha256=sha, grant="opaque-grant"
                )
        self.assertEqual("DOCUMENT_TOO_LARGE", caught.exception.code)

    async def test_redirect_permanent_4xx_5xx_and_network_failures_are_distinct(self):
        def redirect(request: httpx.Request) -> httpx.Response:
            return httpx.Response(302, headers={"Location": "https://example.invalid/private"})

        with self._patch_transport(redirect):
            with self.assertRaises(JavaRejected) as redirected:
                await self.client.download_knowledge_file(
                    10, file_id=30, sha256="a" * 64, grant="opaque-grant"
                )
        self.assertEqual("JAVA_REDIRECT_REJECTED", redirected.exception.code)

        def rejected(request: httpx.Request) -> httpx.Response:
            return httpx.Response(404, json={"error": "private details"})

        with self._patch_transport(rejected):
            with self.assertRaises(JavaRejected) as permanent:
                await self.client.knowledge_file_grant(10)
        self.assertEqual(404, permanent.exception.status_code)

        def unavailable(request: httpx.Request) -> httpx.Response:
            return httpx.Response(503, json={"error": "down"})

        with self._patch_transport(unavailable):
            with self.assertRaises(JavaUnavailable) as temporary:
                await self.client.knowledge_file_grant(10)
        self.assertNotIsInstance(temporary.exception, JavaRejected)

        def network(request: httpx.Request) -> httpx.Response:
            raise httpx.ConnectError("synthetic outage", request=request)

        with self._patch_transport(network):
            with self.assertRaises(JavaUnavailable) as outage:
                await self.client.knowledge_file_grant(10)
        self.assertNotIsInstance(outage.exception, JavaRejected)


if __name__ == "__main__":
    unittest.main()
