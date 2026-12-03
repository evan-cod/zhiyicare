"""调用 Java 内部接口。

Python 不直连 MySQL。所有业务数据都经 Java 授权后以最小字段集返回。
"""

from __future__ import annotations

import logging
from typing import Any

import httpx

from zhiyi_ai.core.settings import Settings

logger = logging.getLogger(__name__)


class JavaUnavailable(RuntimeError):
    pass


class JavaClient:
    def __init__(self, settings: Settings) -> None:
        self._base = settings.java_base_url.rstrip("/")
        self._headers = {"X-Service-Token": settings.java_service_token}
        self._timeout = settings.java_timeout_seconds

    async def get(self, path: str, params: dict | None = None) -> Any:
        return await self._request("GET", path, params=params)

    async def post(self, path: str, body: dict | None = None) -> Any:
        return await self._request("POST", path, json=body)

    async def _request(self, method: str, path: str, **kwargs) -> Any:
        try:
            async with httpx.AsyncClient(timeout=self._timeout) as client:
                response = await client.request(
                    method, self._base + path, headers=self._headers, **kwargs
                )
        except httpx.HTTPError as exc:
            logger.warning("调用 Java 失败 %s %s: %s", method, path, exc)
            raise JavaUnavailable(str(exc)) from exc
        if response.status_code >= 400:
            logger.warning("Java 返回 %s %s: %s", response.status_code, path, response.text[:200])
            raise JavaUnavailable(f"Java {response.status_code}: {response.text[:200]}")
        payload = response.json()
        return payload.get("data", payload)

    async def download_file(self, file_id: int) -> bytes:
        try:
            async with httpx.AsyncClient(timeout=self._timeout) as client:
                response = await client.get(
                    f"{self._base}/internal/v1/ai/files/{file_id}/content", headers=self._headers
                )
        except httpx.HTTPError as exc:
            raise JavaUnavailable(str(exc)) from exc
        if response.status_code >= 400:
            raise JavaUnavailable(f"取文件失败 {file_id}: {response.status_code}")
        return response.content
