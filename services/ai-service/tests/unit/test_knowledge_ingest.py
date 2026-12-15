from __future__ import annotations

import hashlib
import io
import unittest
from types import SimpleNamespace

import pymupdf
from docx import Document

from zhiyi_ai.application.knowledge_ingest import IngestFailed, ingest_version
from zhiyi_ai.infrastructure.http.java_client import JavaRejected, JavaUnavailable


class FakeJava:
    def __init__(self, source: dict, content: bytes = b"", *, grant_error: Exception | None = None) -> None:
        self.source = source
        self.content = content
        self.grant_error = grant_error
        self.posts: list[tuple[str, dict | None]] = []
        self.downloads: list[dict] = []

    async def post(self, path: str, body: dict | None = None) -> dict:
        self.posts.append((path, body))
        if path.endswith("/started"):
            return {"accepted": True}
        if path.endswith("/ingested"):
            return {"accepted": True}
        return {}

    async def get(self, path: str) -> dict:
        return self.source

    async def knowledge_file_grant(self, version_id: int) -> str:
        if self.grant_error:
            raise self.grant_error
        return "synthetic-grant-never-logged"

    async def download_knowledge_file(self, version_id: int, **descriptor) -> bytes:
        self.downloads.append(descriptor)
        return self.content


class FakeEmbeddings:
    dimensions = 2

    def __init__(self) -> None:
        self.inputs: list[list[str]] = []

    async def embed(self, texts: list[str]) -> list[list[float]]:
        self.inputs.append(texts)
        return [[0.1, 0.2] for _ in texts]


class FakeVectors:
    def __init__(self) -> None:
        self.replacements: list[tuple[list[dict], list[list[float]]]] = []

    def replace(self, payload: list[dict], vectors: list[list[float]]) -> None:
        self.replacements.append((payload, vectors))


class KnowledgeIngestTest(unittest.IsolatedAsyncioTestCase):
    def _container(self, source: dict, content: bytes = b"", *, grant_error: Exception | None = None):
        java = FakeJava(source, content, grant_error=grant_error)
        embeddings = FakeEmbeddings()
        vectors = FakeVectors()
        container = SimpleNamespace(
            java=java,
            embeddings=embeddings,
            vectors=vectors,
            settings=SimpleNamespace(embedding_model="synthetic-embedding", document_max_chars=200_000),
        )
        return container, java, embeddings, vectors

    @staticmethod
    def _source(name: str, content_type: str, content: bytes) -> dict:
        return {
            "versionId": 10,
            "documentId": 20,
            "versionNo": 3,
            "title": "合成护理知识",
            "sourceText": "",
            "fileId": 30,
            "hasFile": True,
            "originalName": name,
            "contentType": content_type,
            "sizeBytes": len(content),
            "sha256": hashlib.sha256(content).hexdigest(),
        }

    async def test_pdf_text_layer_keeps_page_numbers_before_embedding(self):
        content = self._pdf(["第一页正文\n按流程记录血压。", "第二页正文\n复核并签名。"])
        container, java, embeddings, vectors = self._container(
            self._source("sop.pdf", "application/pdf", content), content
        )

        await ingest_version(container, 10)

        embedded = "\n".join(embeddings.inputs[0])
        self.assertIn("【第 1 页】", embedded)
        self.assertIn("【第 2 页】", embedded)
        self.assertIn("复核并签名", embedded)
        self.assertEqual("synthetic-grant-never-logged", java.downloads[0]["grant"])
        self.assertEqual(1, len(vectors.replacements))
        self.assertTrue(any(path.endswith("/ingested") for path, _ in java.posts))
        self.assertFalse(any(path.endswith("/ingest-failed") for path, _ in java.posts))

    async def test_docx_uses_real_parser_and_marks_ready(self):
        content = self._docx("合成 DOCX 正文", "操作后复核")
        container, java, embeddings, vectors = self._container(
            self._source(
                "sop.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                content,
            ),
            content,
        )

        await ingest_version(container, 10)

        embedded = "\n".join(embeddings.inputs[0])
        self.assertIn("合成 DOCX 正文", embedded)
        self.assertIn("项目 | 操作后复核", embedded)
        self.assertEqual(1, len(vectors.replacements))
        self.assertTrue(any(path.endswith("/ingested") for path, _ in java.posts))

    async def test_scanned_pdf_fails_without_embedding_upsert_or_ready(self):
        content = self._pdf([""])
        container, java, embeddings, vectors = self._container(
            self._source("scan.pdf", "application/pdf", content), content
        )

        with self.assertRaises(IngestFailed):
            await ingest_version(container, 10)

        self.assertEqual([], embeddings.inputs)
        self.assertEqual([], vectors.replacements)
        failure = next(body for path, body in java.posts if path.endswith("/ingest-failed"))
        self.assertEqual("DOCUMENT_TEXT_MISSING", failure["code"])
        self.assertFalse(any(path.endswith("/ingested") for path, _ in java.posts))

    async def test_corrupt_docx_and_text_overflow_never_reach_embeddings(self):
        for content, expected_code in [(b"PK\x03\x04broken", "DOCUMENT_UNREADABLE"), (self._docx("超长正文"), "DOCUMENT_TEXT_TOO_LARGE")]:
            with self.subTest(expected_code=expected_code):
                container, java, embeddings, vectors = self._container(
                    self._source(
                        "broken.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        content,
                    ),
                    content,
                )
                if expected_code == "DOCUMENT_TEXT_TOO_LARGE":
                    container.settings.document_max_chars = 2
                with self.assertRaises(IngestFailed):
                    await ingest_version(container, 10)
                self.assertEqual([], embeddings.inputs)
                self.assertEqual([], vectors.replacements)
                failure = next(body for path, body in java.posts if path.endswith("/ingest-failed"))
                self.assertEqual(expected_code, failure["code"])

    async def test_java_unavailable_is_not_reported_as_document_failure(self):
        content = self._pdf(["正文"])
        container, java, embeddings, vectors = self._container(
            self._source("sop.pdf", "application/pdf", content), content,
            grant_error=JavaUnavailable("synthetic network outage"),
        )

        with self.assertRaises(JavaUnavailable):
            await ingest_version(container, 10)

        self.assertFalse(any(path.endswith("/ingest-failed") for path, _ in java.posts))
        self.assertEqual([], embeddings.inputs)
        self.assertEqual([], vectors.replacements)

    async def test_permanent_grant_rejection_uses_safe_failure_body(self):
        content = self._pdf(["正文"])
        container, java, embeddings, _ = self._container(
            self._source("sop.pdf", "application/pdf", content), content,
            grant_error=JavaRejected("upstream private response", status_code=403),
        )

        with self.assertRaises(IngestFailed):
            await ingest_version(container, 10)

        failure = next(body for path, body in java.posts if path.endswith("/ingest-failed"))
        self.assertEqual({"code", "message"}, set(failure))
        self.assertEqual("JAVA_REQUEST_REJECTED", failure["code"])
        self.assertNotIn("upstream private response", failure["message"])
        self.assertEqual([], embeddings.inputs)

    async def test_plain_file_and_existing_source_text_behavior_regressions(self):
        plain = "# 合成文本\n保持原有纯文本导入。".encode()
        container, _, embeddings, _ = self._container(
            self._source("sop.md", "text/markdown", plain), plain
        )
        await ingest_version(container, 10)
        self.assertIn("保持原有纯文本导入", "\n".join(embeddings.inputs[0]))

        source = {
            "versionId": 10, "documentId": 20, "versionNo": 3, "title": "合成文本",
            "sourceText": "# 正文\n原有在线文本", "fileId": 0, "hasFile": False,
        }
        container, java, embeddings, _ = self._container(source)
        await ingest_version(container, 10)
        self.assertIn("原有在线文本", "\n".join(embeddings.inputs[0]))
        self.assertEqual([], java.downloads)

    async def test_text_file_limits_and_utf8_are_enforced_before_embedding(self):
        cases = [
            (b"a" * (512 * 1024 + 1), "DOCUMENT_TOO_LARGE"),
            (b"\xc3(", "DOCUMENT_TEXT_ENCODING"),
            (b"a" * 200_001, "DOCUMENT_TEXT_TOO_LARGE"),
        ]
        for content, expected_code in cases:
            with self.subTest(expected_code=expected_code):
                container, _, embeddings, vectors = self._container(
                    self._source("limits.txt", "text/plain", content), content
                )
                with self.assertRaises(IngestFailed):
                    await ingest_version(container, 10)
                failure = next(body for path, body in container.java.posts
                               if path.endswith("/ingest-failed"))
                self.assertEqual(expected_code, failure["code"])
                self.assertEqual([], embeddings.inputs)
                self.assertEqual([], vectors.replacements)

    @staticmethod
    def _pdf(lines: list[str]) -> bytes:
        document = pymupdf.open()
        for line in lines:
            page = document.new_page(width=595, height=842)
            if line:
                page.insert_text((72, 72), line, fontname="china-s", fontsize=14)
        return document.tobytes()

    @staticmethod
    def _docx(*paragraphs: str) -> bytes:
        document = Document()
        for paragraph in paragraphs:
            document.add_paragraph(paragraph)
        table = document.add_table(rows=1, cols=2)
        table.cell(0, 0).text = "项目"
        table.cell(0, 1).text = "操作后复核"
        output = io.BytesIO()
        document.save(output)
        return output.getvalue()


if __name__ == "__main__":
    unittest.main()
