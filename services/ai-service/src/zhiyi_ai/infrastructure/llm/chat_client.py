"""OpenAI 兼容对话模型适配；推理内容与正文始终分离。"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import AsyncIterator, Sequence

from openai import APIError, APITimeoutError, AsyncOpenAI

from zhiyi_ai.core.settings import Settings

logger = logging.getLogger(__name__)


class LlmUnavailable(RuntimeError):
    """模型不可用（超时、限流、上游错误），调用方应降级而不是伪造回答。"""


@dataclass
class ChatMessage:
    role: str
    content: str


@dataclass
class CompletionResult:
    text: str
    finish_reason: str | None = None


class ChatClient:
    def __init__(self, settings: Settings) -> None:
        self._settings = settings
        self._client = AsyncOpenAI(
            base_url=settings.llm_base_url,
            api_key=settings.llm_api_key,
            timeout=settings.llm_timeout_seconds,
            max_retries=settings.llm_max_retries,
        )

    async def stream(
        self,
        messages: Sequence[ChatMessage],
        *,
        temperature: float = 0.2,
        max_tokens: int | None = None,
    ) -> AsyncIterator[CompletionResult]:
        payload = [{"role": m.role, "content": m.content} for m in messages]
        try:
            stream = await self._client.chat.completions.create(
                model=self._settings.llm_model,
                messages=payload,
                temperature=temperature,
                max_tokens=max_tokens or self._settings.answer_max_tokens,
                stream=True,
            )
            async with stream:
                async for event in stream:
                    if not event.choices:
                        continue
                    choice = event.choices[0]
                    # 只转发正文和结束原因，忽略推理内容和统计帧。
                    if choice.delta.content or choice.finish_reason:
                        yield CompletionResult(choice.delta.content or "", choice.finish_reason)
        except (APITimeoutError, APIError) as exc:
            logger.warning("对话模型调用失败: %s", exc)
            raise LlmUnavailable(str(exc)) from exc

    async def complete(self, messages: Sequence[ChatMessage], *, temperature: float = 0.1,
                       max_tokens: int | None = None) -> str:
        result = await self.complete_detailed(
            messages, temperature=temperature, max_tokens=max_tokens)
        return result.text

    async def complete_detailed(
        self,
        messages: Sequence[ChatMessage],
        *,
        temperature: float = 0.1,
        max_tokens: int | None = None,
    ) -> CompletionResult:
        """非流式调用，同时保留 finish_reason，供报告质量门识别截断。"""
        payload = [{"role": m.role, "content": m.content} for m in messages]
        try:
            result = await self._client.chat.completions.create(
                model=self._settings.llm_model,
                messages=payload,
                temperature=temperature,
                max_tokens=max_tokens or self._settings.answer_max_tokens,
            )
            choice = result.choices[0]
            return CompletionResult(
                text=choice.message.content or "",
                finish_reason=choice.finish_reason,
            )
        except (APITimeoutError, APIError) as exc:
            logger.warning("对话模型调用失败: %s", exc)
            raise LlmUnavailable(str(exc)) from exc
