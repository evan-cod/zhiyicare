"""对话模型适配（OpenAI 兼容接口）。

qwen4-max 等推理模型会在流式响应中先输出 reasoning_content，再接正文。
本适配器把两者分开：正文进入回答，推理内容只统计长度，绝不返回给浏览器。
"""

from __future__ import annotations

import logging
from dataclasses import dataclass, field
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
class StreamChunk:
    text: str = ""
    reasoning_tokens: int = 0
    finish_reason: str | None = None
    usage: dict = field(default_factory=dict)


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
    ) -> AsyncIterator[StreamChunk]:
        payload = [{"role": m.role, "content": m.content} for m in messages]
        try:
            stream = await self._client.chat.completions.create(
                model=self._settings.llm_model,
                messages=payload,
                temperature=temperature,
                max_tokens=max_tokens or self._settings.answer_max_tokens,
                stream=True,
                stream_options={"include_usage": True},
            )
            async with stream:
                async for event in stream:
                    choice = event.choices[0] if event.choices else None
                    if choice is None:
                        if event.usage:
                            yield StreamChunk(usage={"completion_tokens": event.usage.completion_tokens,
                                                     "prompt_tokens": event.usage.prompt_tokens})
                        continue
                    delta = choice.delta
                    reasoning = getattr(delta, "reasoning_content", None) or ""
                    yield StreamChunk(
                        text=delta.content or "",
                        reasoning_tokens=len(reasoning),
                        finish_reason=choice.finish_reason,
                    )
        except (APITimeoutError, APIError) as exc:  # 上游故障与超时统一降级
            logger.warning("对话模型调用失败: %s", exc)
            raise LlmUnavailable(str(exc)) from exc

    async def complete(self, messages: Sequence[ChatMessage], *, temperature: float = 0.1,
                       max_tokens: int | None = None) -> str:
        """非流式调用，用于需要完整文本的内部步骤（如引用校验）。"""
        payload = [{"role": m.role, "content": m.content} for m in messages]
        try:
            result = await self._client.chat.completions.create(
                model=self._settings.llm_model,
                messages=payload,
                temperature=temperature,
                max_tokens=max_tokens or self._settings.answer_max_tokens,
            )
            return result.choices[0].message.content or ""
        except (APITimeoutError, APIError) as exc:
            logger.warning("对话模型调用失败: %s", exc)
            raise LlmUnavailable(str(exc)) from exc
