"""向量模型适配（OpenAI 兼容接口）。"""

from __future__ import annotations

import logging

from openai import APIError, AsyncOpenAI

from zhiyi_ai.core.settings import Settings

logger = logging.getLogger(__name__)


class EmbeddingUnavailable(RuntimeError):
    pass


class EmbeddingClient:
    def __init__(self, settings: Settings) -> None:
        self._settings = settings
        self._client = AsyncOpenAI(
            base_url=settings.embedding_base_url,
            api_key=settings.embedding_api_key,
            timeout=settings.llm_timeout_seconds,
            max_retries=settings.llm_max_retries,
        )

    @property
    def dimensions(self) -> int:
        return self._settings.embedding_dimensions

    async def embed(self, texts: list[str]) -> list[list[float]]:
        if not texts:
            return []
        vectors: list[list[float]] = []
        batch = self._settings.embedding_batch_size
        for start in range(0, len(texts), batch):
            chunk = texts[start:start + batch]
            try:
                response = await self._client.embeddings.create(
                    model=self._settings.embedding_model,
                    input=chunk,
                    dimensions=self._settings.embedding_dimensions,
                )
            except APIError as exc:
                logger.warning("向量模型调用失败: %s", exc)
                raise EmbeddingUnavailable(str(exc)) from exc
            # 按 index 排序，避免供应商返回顺序与输入不一致
            ordered = sorted(response.data, key=lambda item: item.index)
            vectors.extend([item.embedding for item in ordered])
        return vectors
