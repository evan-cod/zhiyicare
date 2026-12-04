"""问答图状态。

只保存必要输入、引用与受控中间结果；不保存模型思维过程。
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any


@dataclass
class Citation:
    document_id: int
    document_title: str
    document_version: int
    section: str
    chunk_id: str
    snippet: str
    score: float


@dataclass
class ChatState:
    # 输入。全部给默认值：LangGraph 会用它作为 state schema 来校验节点返回值，
    # 有必填字段会在 _coerce_state 阶段直接抛 TypeError。
    user_id: int = 0
    roles: list[str] = field(default_factory=list)
    supervisor: bool = False
    resident_scope: list[int] | None = None  # None = 全机构
    question: str = ""
    history: list[dict[str, str]] = field(default_factory=list)

    # 路由
    intent: str = "unsupported"  # assistant / knowledge / business / mixed / unsupported

    # 中间结果
    retrieved: list[Citation] = field(default_factory=list)
    tool_results: list[dict[str, Any]] = field(default_factory=list)
    tool_calls: int = 0
    steps: int = 0

    # 输出
    answer: str = ""
    citations: list[Citation] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)
    finish_reason: str = "stop"
    answer_source: str = "GENERAL"
    retrieval_status: str = "NOT_REQUESTED"
    refused: bool = False
