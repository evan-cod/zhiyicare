"""调用 Java 内部接口。

Python 不直连 MySQL。所有业务数据都经 Java 授权后以最小字段集返回。
"""

from __future__ import annotations

import hashlib
import hmac
import logging
import re
from typing import Any
from urllib.parse import quote

import httpx

from zhiyi_ai.core.settings import Settings
from zhiyi_ai.parsers.models import FileDescriptor

logger = logging.getLogger(__name__)

_KNOWLEDGE_PATH = "/internal/v1/ai/knowledge/versions"
_REPORT_PATH = "/internal/v1/ai/reports"
_KNOWLEDGE_FILE_MAX_BYTES = 20 * 1024 * 1024
_SHA256 = re.compile(r"^[0-9a-f]{64}$")


class JavaUnavailable(RuntimeError):
    """网络错误、超时、重定向以外的上游异常或 5xx，可等待后续对账。"""


class JavaRejected(JavaUnavailable):
    """永久 4xx/重定向或文件完整性校验失败，不应把底层响应暴露给读者。"""

    def __init__(self, message: str, *, status_code: int | None = None,
                 code: str = "JAVA_REQUEST_REJECTED") -> None:
        super().__init__(message)
        self.status_code = status_code
        self.code = code


class JavaClient:
    def __init__(self, settings: Settings) -> None:
        self._base = settings.java_base_url.rstrip("/")
        self._headers = {"X-Service-Token": settings.java_service_token}
        self._timeout = settings.java_timeout_seconds
        self._report_file_max_bytes = int(getattr(
            settings, "report_max_file_bytes", 20 * 1024 * 1024))

    async def get(self, path: str, params: dict | None = None) -> Any:
        return await self._request("GET", path, params=params)

    async def post(self, path: str, body: dict | None = None) -> Any:
        return await self._request("POST", path, json=body)

    async def _request(self, method: str, path: str, **kwargs) -> Any:
        try:
            async with httpx.AsyncClient(timeout=self._timeout, follow_redirects=False) as client:
                response = await client.request(
                    method, self._base + path, headers=self._headers, **kwargs
                )
        except httpx.HTTPError as exc:
            logger.warning("调用 Java 失败 %s %s: %s", method, path, exc)
            raise JavaUnavailable(str(exc)) from exc
        self._raise_for_status(response, method, path)
        payload = response.json()
        return payload.get("data", payload)

    async def knowledge_file_grant(self, version_id: int) -> str:
        """只从固定路径获取短期授权；令牌不会进入 URL 或日志。"""
        payload = await self.post(f"{_KNOWLEDGE_PATH}/{version_id}/file-grant", {})
        grant = payload.get("grant")
        if not isinstance(grant, str) or not grant:
            raise JavaRejected("Java 未返回有效的知识文件授权", code="FILE_GRANT_INVALID")
        return grant

    async def download_knowledge_file(
        self,
        version_id: int,
        *,
        file_id: int,
        sha256: str,
        grant: str,
        size_bytes: int | None = None,
    ) -> bytes:
        """流式读取至多 20 MiB，并同时核对描述符、响应头和实际字节摘要。"""
        expected_sha = str(sha256 or "").lower()
        if int(file_id) <= 0:
            raise JavaRejected("知识文件描述符无效", code="FILE_DESCRIPTOR_INVALID")
        if not _SHA256.fullmatch(expected_sha) or not grant:
            raise JavaRejected("知识文件描述符缺少有效摘要或授权", code="FILE_DESCRIPTOR_INVALID")
        path = f"{_KNOWLEDGE_PATH}/{version_id}/file/content"
        content = bytearray()
        digest = hashlib.sha256()
        try:
            async with httpx.AsyncClient(timeout=self._timeout, follow_redirects=False) as client:
                async with client.stream(
                    "GET", self._base + path,
                    headers={**self._headers, "X-File-Grant": grant},
                ) as response:
                    if response.status_code != 200:
                        await response.aread()
                        self._raise_for_status(response, "GET", path)
                    response_sha = response.headers.get("X-File-Sha256", "").lower()
                    if not _SHA256.fullmatch(response_sha):
                        raise JavaRejected("知识文件响应缺少有效摘要", code="FILE_SHA256_MISSING")
                    if not hmac.compare_digest(response_sha, expected_sha):
                        raise JavaRejected("知识文件响应摘要与版本描述符不一致",
                                           code="FILE_INTEGRITY_MISMATCH")
                    async for block in response.aiter_bytes():
                        if len(content) + len(block) > _KNOWLEDGE_FILE_MAX_BYTES:
                            raise JavaRejected("知识文件超过 20 MiB 限制", code="DOCUMENT_TOO_LARGE")
                        content.extend(block)
                        digest.update(block)
        except JavaRejected:
            raise
        except httpx.HTTPError as exc:
            raise JavaUnavailable(str(exc)) from exc

        actual_sha = digest.hexdigest()
        if not hmac.compare_digest(actual_sha, expected_sha):
            raise JavaRejected("知识文件实际字节摘要与版本描述符不一致", code="FILE_INTEGRITY_MISMATCH")
        if size_bytes is not None and len(content) != int(size_bytes):
            raise JavaRejected("知识文件实际大小与版本描述符不一致", code="FILE_SIZE_MISMATCH")
        return bytes(content)

    async def download_report_file(
        self,
        *,
        report_id: int | str,
        input_revision: int,
        attempt: int,
        idempotency_key: str,
        descriptor: FileDescriptor | dict,
    ) -> bytes:
        """按报告不可变坐标取短期授权，再流式下载并核验附件。

        grant 只存在于内存和请求头，不进入 URL、日志或作业文档。
        """
        try:
            item = descriptor if isinstance(descriptor, FileDescriptor) else FileDescriptor.from_dict(descriptor)
            expected_size = int(item.size_bytes)
            revision = int(input_revision)
            run_attempt = int(attempt)
        except (TypeError, ValueError, AttributeError) as exc:
            raise JavaRejected("报告附件描述符无效", code="FILE_DESCRIPTOR_INVALID") from exc
        expected_sha = str(item.sha256 or "").lower()
        if (not item.file_id or not idempotency_key or expected_size <= 0
                or revision <= 0 or run_attempt <= 0 or not _SHA256.fullmatch(expected_sha)):
            raise JavaRejected("报告附件描述符或作业坐标无效", code="FILE_DESCRIPTOR_INVALID")

        file_path = (
            f"{_REPORT_PATH}/{quote(str(report_id), safe='')}"
            f"/input-revisions/{revision}/files/{quote(str(item.file_id), safe='')}"
        )
        grant_payload = await self.post(
            file_path + "/grant",
            {"attempt": run_attempt, "idempotencyKey": str(idempotency_key)},
        )
        grant = grant_payload.get("grant") if isinstance(grant_payload, dict) else None
        if not isinstance(grant, str) or not grant:
            raise JavaRejected("Java 未返回有效的报告文件授权", code="FILE_GRANT_INVALID")

        content = bytearray()
        digest = hashlib.sha256()
        stream_limit = min(expected_size, self._report_file_max_bytes)
        try:
            async with httpx.AsyncClient(timeout=self._timeout, follow_redirects=False) as client:
                async with client.stream(
                    "GET", self._base + file_path + "/content",
                    headers={**self._headers, "X-File-Grant": grant},
                ) as response:
                    if response.status_code != 200:
                        await response.aread()
                        self._raise_for_status(response, "GET", file_path + "/content")
                    response_sha = response.headers.get("X-File-Sha256", "").lower()
                    if not _SHA256.fullmatch(response_sha):
                        raise JavaRejected("报告文件响应缺少有效摘要", code="FILE_SHA256_MISSING")
                    if not hmac.compare_digest(response_sha, expected_sha):
                        raise JavaRejected("报告文件响应摘要与附件描述符不一致",
                                           code="FILE_INTEGRITY_MISMATCH")
                    async for block in response.aiter_bytes():
                        size = len(content) + len(block)
                        if size > stream_limit:
                            code = "FILE_SIZE_MISMATCH" if size > expected_size else "DOCUMENT_TOO_LARGE"
                            raise JavaRejected("报告文件超过描述符或服务大小限制", code=code)
                        content.extend(block)
                        digest.update(block)
        except JavaRejected:
            raise
        except httpx.HTTPError as exc:
            raise JavaUnavailable("Java 报告文件下载暂时不可用") from exc

        if len(content) != expected_size:
            raise JavaRejected("报告文件实际大小与附件描述符不一致", code="FILE_SIZE_MISMATCH")
        if not hmac.compare_digest(digest.hexdigest(), expected_sha):
            raise JavaRejected("报告文件实际字节摘要与附件描述符不一致",
                               code="FILE_INTEGRITY_MISMATCH")
        return bytes(content)

    def _raise_for_status(self, response: httpx.Response, method: str, path: str) -> None:
        status = response.status_code
        if 300 <= status < 400:
            raise JavaRejected(f"Java 返回不允许的重定向 {status}", status_code=status,
                               code="JAVA_REDIRECT_REJECTED")
        if 400 <= status < 500:
            logger.warning("Java 拒绝请求 %s %s: status=%s", method, path, status)
            raise JavaRejected(f"Java 永久拒绝请求 {status}", status_code=status)
        if status >= 500:
            logger.warning("Java 暂时不可用 %s %s: status=%s", method, path, status)
            raise JavaUnavailable(f"Java {status}")
