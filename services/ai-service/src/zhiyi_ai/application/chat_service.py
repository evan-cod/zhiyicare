"""会话与问答编排：请求去重、历史组装、流式事件生成。

同一会话同一时刻只允许一个进行中的提问；重复的 clientRequestId 直接复用请求记录，
不会重复调用模型（避免重复计费与历史交错）。
"""

from __future__ import annotations

import asyncio
import json
import logging
import uuid
from datetime import datetime, timezone
from typing import AsyncIterator

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.graphs.chat.graph import build_graph
from zhiyi_ai.graphs.chat.state import ChatState

logger = logging.getLogger(__name__)


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class ConversationBusy(RuntimeError):
    pass


class DuplicateRequest(RuntimeError):
    pass


async def load_history(container: Container, conversation_id: str, turns: int) -> list[dict[str, str]]:
    cursor = container.mongo.messages.find({"conversationId": conversation_id}) \
        .sort("createdAt", -1).limit(turns * 2)
    rows = await cursor.to_list(length=turns * 2)
    rows.reverse()
    return [{"role": m["role"], "content": m["content"]} for m in rows if m.get("content")]


async def begin_request(container: Container, conversation_id: str, client_request_id: str,
                        owner_id: int, question: str) -> dict:
    existing = await container.mongo.chat_requests.find_one(
        {"conversationId": conversation_id, "clientRequestId": client_request_id})
    if existing:
        if existing.get("question") != question:
            raise DuplicateRequest("同一请求标识对应了不同的问题")
        return existing

    # 会话内互斥：用原子条件更新领取 activeRequest
    claimed = await container.mongo.conversations.find_one_and_update(
        {"_id": conversation_id, "activeRequestId": None},
        {"$set": {"activeRequestId": client_request_id, "updatedAt": utcnow()}},
    )
    if claimed is None:
        active = await container.mongo.conversations.find_one({"_id": conversation_id})
        if active and active.get("activeRequestId") == client_request_id:
            return await container.mongo.chat_requests.find_one(
                {"conversationId": conversation_id, "clientRequestId": client_request_id}) or {}
        raise ConversationBusy("该会话还有一条回答正在生成")

    request = {
        "conversationId": conversation_id,
        "clientRequestId": client_request_id,
        "ownerUserId": owner_id,
        "question": question,
        "status": "RUNNING",
        "messageId": None,
        "createdAt": utcnow(),
        "leaseExpiresAt": utcnow(),
    }
    try:
        await container.mongo.chat_requests.insert_one(request)
    except Exception:
        # 并发插入同一请求标识：唯一索引兜底，释放会话占用
        await container.mongo.conversations.update_one(
            {"_id": conversation_id}, {"$set": {"activeRequestId": None}})
        raise
    return request


async def finish_request(container: Container, conversation_id: str, client_request_id: str,
                         status: str, answer: str, citations: list[dict]) -> str:
    message_id = uuid.uuid4().hex
    await container.mongo.messages.insert_one({
        "conversationId": conversation_id,
        "messageId": message_id,
        "role": "assistant",
        "content": answer,
        "citations": citations,
        "completionStatus": status,
        "createdAt": utcnow(),
    })
    await container.mongo.chat_requests.update_one(
        {"conversationId": conversation_id, "clientRequestId": client_request_id},
        {"$set": {"status": status, "messageId": message_id, "finishedAt": utcnow()}})
    await container.mongo.conversations.update_one(
        {"_id": conversation_id},
        {"$set": {"activeRequestId": None, "updatedAt": utcnow()},
         "$inc": {"messageCount": 1}})
    return message_id


async def stream_answer(container: Container, conversation_id: str, client_request_id: str,
                        owner_id: int, question: str, user_context: dict,
                        history: list[dict[str, str]]) -> AsyncIterator[dict]:
    """产出事件字典，由路由层编码为 SSE。

    事件顺序：accepted → stage* → delta* → citation* → done|error。
    每个连接最多一个 done 或 error。
    """
    yield {"event": "accepted", "data": {"conversationId": conversation_id,
                                         "clientRequestId": client_request_id}}

    graph = build_graph(container)
    state = ChatState(
        user_id=owner_id,
        roles=list(user_context.get("roles") or []),
        supervisor=bool(user_context.get("supervisor")),
        resident_scope=user_context.get("residentScope"),
        question=question,
        history=history,
    )

    yield {"event": "stage", "data": {"stage": "routing", "label": "正在理解问题"}}

    final_state: ChatState | None = None
    try:
        # 必须传 dict：节点返回的是字段子集，LangGraph 负责合并成完整状态
        async for event in graph.astream(state, stream_mode="values"):
            if isinstance(event, dict):
                final_state = ChatState(**event) if not isinstance(event, ChatState) else event
            elif isinstance(event, ChatState):
                final_state = event
            if final_state is None:
                continue
            stage = final_state.last_stage if hasattr(final_state, "last_stage") else None
            label = {
                "retrieve": "正在检索护理规范",
                "business": "正在查询业务数据",
                "compose": "正在整理回答",
            }.get(stage or "", None)
            if label:
                yield {"event": "stage", "data": {"stage": stage, "label": label}}
    except Exception as exc:  # 任何节点异常都要以 error 事件收尾
        logger.exception("问答图执行失败")
        message_id = await finish_request(container, conversation_id, client_request_id,
                                          "INTERRUPTED", "生成过程中出现错误。", [])
        yield {"event": "error", "data": {"code": "AI_FAILURE", "message": "生成回答时出现错误，请重试",
                                          "retryable": True, "messageId": message_id}}
        return

    assert final_state is not None
    answer = final_state.answer
    citations = [{"documentId": c.document_id, "documentTitle": c.document_title,
                  "documentVersion": c.document_version, "section": c.section,
                  "chunkId": c.chunk_id, "snippet": c.snippet} for c in final_state.citations]

    # 先在服务端持久化，再发送 done；前端断开也能查到最终消息
    message_id = await finish_request(container, conversation_id, client_request_id,
                                      "COMPLETED", answer, citations)

    # 以句子为单位增量下发，避免一次推送整段导致首段延迟
    for piece in _split_for_stream(answer):
        yield {"event": "delta", "data": {"text": piece}}
    for citation in citations:
        yield {"event": "citation", "data": citation}
    payload = {"messageId": message_id, "finishReason": "stop",
               "warnings": final_state.warnings}
    yield {"event": "done", "data": payload}


def _split_for_stream(text: str, size: int = 24) -> list[str]:
    if not text:
        return []
    return [text[i:i + size] for i in range(0, len(text), size)]


def encode_sse(event: dict) -> str:
    return f"event: {event['event']}\ndata: {json.dumps(event['data'], ensure_ascii=False)}\n\n"
