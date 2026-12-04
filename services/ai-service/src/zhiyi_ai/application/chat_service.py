"""会话与问答编排：请求去重、历史组装、流式事件生成。

同一会话同一时刻只允许一个进行中的提问；重复的 clientRequestId 直接复用请求记录，
不会重复调用模型（避免重复计费与历史交错）。
"""

from __future__ import annotations

import asyncio
import json
import logging
import uuid
from contextlib import aclosing
from datetime import datetime, timezone
from typing import AsyncIterator

from anyio import CancelScope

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
    cursor = container.mongo.messages.find({
        "conversationId": conversation_id, "completionStatus": {"$ne": "INTERRUPTED"},
    }).sort([("createdAt", -1), ("_id", -1)]).limit(turns * 2)
    rows = await cursor.to_list(length=turns * 2)
    rows.reverse()
    return [{"role": m["role"], "content": m["content"]} for m in rows if m.get("content")]


async def begin_request(container: Container, conversation_id: str, client_request_id: str,
                        owner_id: int, question: str) -> None:
    existing = await container.mongo.chat_requests.find_one(
        {"conversationId": conversation_id, "clientRequestId": client_request_id})
    if existing:
        if existing.get("question") != question:
            raise DuplicateRequest("同一请求标识对应了不同的问题")
        raise DuplicateRequest("这条问题已经提交，请查看会话消息")

    # 会话内互斥：用原子条件更新领取 activeRequest
    claimed = await container.mongo.conversations.find_one_and_update(
        {"_id": conversation_id, "activeRequestId": None},
        {"$set": {"activeRequestId": client_request_id, "updatedAt": utcnow()}},
    )
    if claimed is None:
        active = await container.mongo.conversations.find_one({"_id": conversation_id})
        if active and active.get("activeRequestId") == client_request_id:
            raise DuplicateRequest("这条问题已经提交，请查看会话消息")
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
            {"_id": conversation_id, "activeRequestId": client_request_id},
            {"$set": {"activeRequestId": None}})
        raise


async def finish_request(container: Container, conversation_id: str, client_request_id: str,
                         status: str, answer: str, citations: list[dict],
                         metadata: dict | None = None, question: str = "") -> str | None:
    message_id = None
    if answer:
        message_id = uuid.uuid4().hex
        messages = [{
            "conversationId": conversation_id,
            "messageId": uuid.uuid4().hex,
            "role": "user",
            "content": question,
            "completionStatus": status,
            "createdAt": utcnow(),
        }, {
            "conversationId": conversation_id,
            "messageId": message_id,
            "role": "assistant",
            "content": answer,
            "citations": citations,
            "completionStatus": status,
            **(metadata or {}),
            "createdAt": utcnow(),
        }]
        await container.mongo.messages.insert_many(messages)
    await container.mongo.chat_requests.update_one(
        {"conversationId": conversation_id, "clientRequestId": client_request_id},
        {"$set": {"status": status, "messageId": message_id, "finishedAt": utcnow()}})
    await container.mongo.conversations.update_one(
        {"_id": conversation_id, "activeRequestId": client_request_id},
        {"$set": {"activeRequestId": None, "updatedAt": utcnow()},
         "$inc": {"messageCount": int(message_id is not None)}})
    return message_id


async def stream_answer(container: Container, conversation_id: str, client_request_id: str,
                        owner_id: int, question: str, user_context: dict,
                        history: list[dict[str, str]] | None = None) -> AsyncIterator[dict]:
    """产出事件字典，由路由层编码为 SSE。

    事件顺序：accepted → stage* → delta* → citation* → done|error。
    每个连接最多一个 done 或 error。
    """
    state = ChatState(
        user_id=owner_id,
        roles=list(user_context.get("roles") or []),
        supervisor=bool(user_context.get("supervisor")),
        resident_scope=user_context.get("residentScope"),
        question=question,
        history=history or [],
    )

    final_state = state
    sequence = 0
    try:
        yield {"event": "accepted", "data": {"conversationId": conversation_id,
                                             "clientRequestId": client_request_id}}
        yield {"event": "stage", "data": {"stage": "routing", "label": "正在理解问题"}}
        if history is None:
            state.history = await load_history(container, conversation_id, container.settings.conversation_history_turns)
        async with aclosing(build_graph(container).astream(state, stream_mode=["values", "custom"])) as events:
            async for mode, event in events:
                if mode == "values":
                    final_state = ChatState(**event)
                    continue
                if event["event"] == "delta":
                    sequence += 1
                    event["data"]["sequence"] = sequence
                yield event
    except (asyncio.CancelledError, GeneratorExit):
        with CancelScope(shield=True):
            await finish_request(container, conversation_id, client_request_id, "INTERRUPTED", "", [])
        raise
    except Exception:  # 任何节点异常都要以 error 事件收尾
        logger.exception("问答图执行失败")
        with CancelScope(shield=True):
            await finish_request(container, conversation_id, client_request_id, "INTERRUPTED", "", [])
        yield {"event": "error", "data": {"code": "AI_FAILURE", "message": "生成回答时出现错误，请重试",
                                          "retryable": True}}
        return

    answer = final_state.answer
    citations = [{"documentId": c.document_id, "documentTitle": c.document_title,
                  "documentVersion": c.document_version, "section": c.section,
                  "chunkId": c.chunk_id, "snippet": c.snippet,
                  "sourceIndex": final_state.retrieved.index(c) + 1} for c in final_state.citations]

    metadata = {"answerSource": final_state.answer_source,
                "retrievalStatus": final_state.retrieval_status,
                "warnings": final_state.warnings}

    # 先在服务端持久化，再发送 done；前端断开也能查到最终消息
    with CancelScope(shield=True):
        message_id = await finish_request(container, conversation_id, client_request_id,
                                          "COMPLETED", answer, citations, metadata, question)
    if sequence == 0 and answer:
        yield {"event": "delta", "data": {"text": answer, "sequence": 1}}
    for citation in citations:
        yield {"event": "citation", "data": citation}
    payload = {"messageId": message_id, "finishReason": final_state.finish_reason,
               **metadata}
    yield {"event": "done", "data": payload}


def encode_sse(event: dict) -> str:
    return f"event: {event['event']}\ndata: {json.dumps(event['data'], ensure_ascii=False)}\n\n"
