"""问答图节点。

每一步只做一件事，失败路径显式返回并写入 warnings，
不把"检索为空"伪装成"有答案"。
"""

from __future__ import annotations

import json
import logging
import re

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.graphs.chat.policies import (
    BLOCKED_PATTERNS, MAX_TOOL_CALLS, MIN_RETRIEVAL_SCORE, SYSTEM_PROMPT,
)
from zhiyi_ai.graphs.chat.state import ChatState, Citation
from zhiyi_ai.infrastructure.llm.chat_client import ChatMessage, LlmUnavailable
from zhiyi_ai.tools.business_tools import TOOL_DEFINITIONS, run_tool

logger = logging.getLogger(__name__)

_ROUTE_PROMPT = """判断用户问题需要哪类资料，只输出一个词。

knowledge：询问护理操作规范、流程、注意事项、标准做法（"怎么做""要注意什么""规范是什么"）。
business：询问具体的机构数据——某位老人的档案信息、当前任务数量与进度、床位占用、统计数字。
mixed：既要操作规范，又要具体数据。
unsupported：与养老护理完全无关（天气、闲聊、编程、新闻等）。

判据：问题里出现具体老人姓名并问其信息、或问"还剩多少/完成了几项/有多少人"→ business。
问题问"应该怎么做/如何操作/有哪些要求"→ knowledge。

问题：{question}"""


async def validate_context(state: ChatState, container: Container) -> ChatState:
    state.steps += 1
    state.last_stage = "validate"
    question = state.question.strip()
    if len(question) > 2000:
        state.question = question[:2000]
    if not state.question:
        state.refused = True
        state.answer = "请输入具体问题。"
        return state
    lowered = state.question.lower()
    for pattern in BLOCKED_PATTERNS:
        if pattern in lowered:
            state.refused = True
            state.answer = "这个问题超出了平台助手的范围，请询问护理规范或机构业务数据。"
            return state
    return state


async def route_intent(state: ChatState, container: Container) -> ChatState:
    state.steps += 1
    state.last_stage = "route"
    if state.refused:
        state.intent = "unsupported"
        return state
    try:
        raw = await container.chat.complete(
            [ChatMessage("system", "你是意图分类器，只输出一个英文单词。"),
             ChatMessage("user", _ROUTE_PROMPT.format(question=state.question))],
            temperature=0.0, max_tokens=64,
        )
    except LlmUnavailable:
        state.warnings.append("意图识别失败，按资料检索处理")
        state.intent = "knowledge"
        return state
    logger.info("意图分类 question=%r raw=%r", state.question, raw.strip()[:80])
    state.intent = _normalize_intent(raw, state.question)
    logger.info("意图结果 question=%r -> %s", state.question, state.intent)
    if state.intent == "unsupported":
        state.refused = True
        state.answer = "这个问题与养老护理业务无关，我只回答护理规范与机构业务相关的内容。"
    return state


_VALID_INTENTS = ("knowledge", "business", "mixed", "unsupported")


def _normalize_intent(raw: str, question: str) -> str:
    """从模型输出中提取意图；取不到时用关键词兜底，避免一律落到 knowledge。"""
    for token in _VALID_INTENTS:
        if re.search(rf"\b{token}\b", raw.lower()):
            return token
    if re.search(r"多少|几项|几人|还剩|完成了|进度|统计|床位占用|状态", question):
        if any(name_like in question for name_like in ("老人", "档案", "任务", "床位")):
            return "business"
    return "knowledge"


async def retrieve_knowledge(state: ChatState, container: Container) -> ChatState:
    state.steps += 1
    state.last_stage = "retrieve"
    if state.refused:
        return state
    published = await container.java.get("/internal/v1/ai/knowledge/published-versions")
    version_map = {int(p["documentId"]): int(p["versionNo"]) for p in published}
    if not version_map:
        state.warnings.append("知识库中还没有已发布的护理规范")
        return state
    vector = (await container.embeddings.embed([state.question]))[0]
    chunks = await _query_vectors(container, vector, version_map)
    state.retrieved = [
        Citation(document_id=c.document_id, document_title=c.document_title,
                 document_version=c.document_version, section=c.section,
                 chunk_id=c.chunk_id, snippet=c.text[:400], score=c.score)
        for c in chunks if c.score >= MIN_RETRIEVAL_SCORE
    ]
    if not state.retrieved:
        state.warnings.append("没有检索到与问题相关的护理规范")
    return state


async def _query_vectors(container, vector, version_map):
    import asyncio
    return await asyncio.to_thread(
        container.vectors.query, vector, version_map, container.settings.retrieval_top_k
    )


async def query_business(state: ChatState, container: Container) -> ChatState:
    state.steps += 1
    state.last_stage = "business"
    if state.refused or state.intent not in {"business", "mixed"}:
        return state
    if state.tool_calls >= MAX_TOOL_CALLS:
        state.warnings.append("业务查询次数已达上限")
        return state

    user_context = _user_context(state)
    # 工具选择同样由模型决定，但只从白名单里挑，参数经校验
    try:
        planner = await container.chat.complete([
            ChatMessage("system", "你只能从给定工具中选择。输出 JSON：{\"tool\": 名称, \"arguments\": {}}；没有合适的输出 {\"tool\": null}。"),
            ChatMessage("user", json.dumps({
                "question": state.question,
                "tools": TOOL_DEFINITIONS,
            }, ensure_ascii=False)),
        ], temperature=0.0, max_tokens=200)
    except LlmUnavailable:
        state.warnings.append("业务查询规划失败")
        return state

    try:
        decision = json.loads(re.search(r"\{.*\}", planner, re.S).group(0))
    except Exception:
        state.warnings.append("未能确定业务查询方式")
        return state
    tool = decision.get("tool")
    if not tool:
        return state
    state.tool_calls += 1
    try:
        result = await run_tool(container, tool, decision.get("arguments") or {}, user_context)
    except Exception as exc:
        logger.warning("业务工具执行失败 %s: %s", tool, exc)
        state.warnings.append("业务查询暂时不可用")
        return state
    state.tool_results.append({"tool": tool, "result": result})
    return state


def _user_context(state: ChatState) -> dict:
    return {
        "userId": state.user_id,
        "roles": state.roles,
        "supervisor": state.supervisor,
        "residentScope": state.resident_scope,
    }


def build_context(state: ChatState) -> str:
    parts: list[str] = []
    if state.retrieved:
        lines = ["【护理规范资料】"]
        for index, citation in enumerate(state.retrieved, start=1):
            lines.append(f"[{index}] {citation.document_title} · {citation.section}\n{citation.snippet}")
        parts.append("\n\n".join(lines))
    if state.tool_results:
        parts.append("【业务查询结果】\n" + json.dumps(state.tool_results, ensure_ascii=False, indent=1))
    return "\n\n".join(parts)


async def compose_answer(state: ChatState, container: Container) -> ChatState:
    state.steps += 1
    state.last_stage = "compose"
    if state.refused:
        return state
    context = build_context(state)
    if not context:
        state.answer = ("现有资料中找不到与该问题相关的内容。"
                        "可以换一种说法，或请护理主管先补充发布相应的护理规范。")
        state.refused = True
        return state

    messages = [ChatMessage("system", SYSTEM_PROMPT)]
    for turn in state.history[-6:]:
        messages.append(ChatMessage(turn["role"], turn["content"]))
    messages.append(ChatMessage("user", f"{context}\n\n【问题】{state.question}"))

    chunks: list[str] = []
    async for piece in container.chat.stream(messages):
        if piece.text:
            chunks.append(piece.text)
    state.answer = "".join(chunks).strip()
    if not state.answer:
        state.answer = "未能生成回答，请稍后重试。"
        state.warnings.append("模型返回空内容")
    return state


async def validate_citations(state: ChatState, container: Container) -> ChatState:
    state.steps += 1
    if state.refused or not state.retrieved:
        state.citations = []
        return state
    referenced = {int(n) for n in re.findall(r"\[(\d{1,2})\]", state.answer)}
    valid = {i for i in referenced if 1 <= i <= len(state.retrieved)}
    if referenced - valid:
        state.warnings.append("回答引用了不存在的来源编号，已移除")
    state.citations = [state.retrieved[i - 1] for i in sorted(valid)]
    if state.retrieved and not state.citations:
        state.warnings.append("回答未标注来源，请对照原文核对")
    return state


async def finalize(state: ChatState, container: Container) -> ChatState:
    state.steps += 1
    return state
