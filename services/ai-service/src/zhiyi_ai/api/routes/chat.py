"""会话与流式问答。

浏览器不会直接访问这里；Java 校验用户权限后转发，并携带 userContext。
"""

from __future__ import annotations

import asyncio
import uuid
from contextlib import aclosing

from anyio import CancelScope
from fastapi import APIRouter, HTTPException
from fastapi.responses import StreamingResponse

from zhiyi_ai.application.chat_service import (
    ConversationBusy, DuplicateRequest, begin_request, encode_sse, stream_answer,
)
from zhiyi_ai.application.dependencies import get_container
from zhiyi_ai.graphs.chat.policies import ASSISTANT_DESCRIPTION, ASSISTANT_NAME

router = APIRouter(prefix="/internal/v1", tags=["chat"])


@router.get("/conversations/assistant")
async def assistant_profile():
    return {
        "name": ASSISTANT_NAME,
        "description": ASSISTANT_DESCRIPTION,
        "model": get_container().settings.llm_model,
    }


@router.post("/conversations")
async def create_conversation(body: dict):
    container = get_container()
    owner_id = int(body.get("ownerUserId") or 0)
    if owner_id <= 0:
        raise HTTPException(status_code=422, detail="缺少 ownerUserId")
    # 会话标识由 Java 生成并下发，保证两侧一致；Java 未提供时才自行生成
    conversation_id = str(body.get("conversationId") or uuid.uuid4().hex)
    await container.mongo.conversations.insert_one({
        "_id": conversation_id,
        "ownerUserId": owner_id,
        "title": str(body.get("title") or "新对话")[:200],
        "activeRequestId": None,
        "messageCount": 0,
        "createdAt": __import__("datetime").datetime.utcnow(),
        "updatedAt": __import__("datetime").datetime.utcnow(),
    })
    return {"conversationId": conversation_id}


@router.get("/conversations/{conversation_id}/messages")
async def list_messages(conversation_id: str, ownerUserId: int, limit: int = 50):
    container = get_container()
    conversation = await container.mongo.conversations.find_one({"_id": conversation_id})
    if not conversation or conversation.get("ownerUserId") != ownerUserId:
        raise HTTPException(status_code=404, detail="会话不存在")
    cursor = container.mongo.messages.find({"conversationId": conversation_id}) \
        .sort([("createdAt", -1), ("_id", -1)]).limit(limit)
    messages = []
    for row in reversed(await cursor.to_list(length=limit)):
        messages.append({
            "messageId": row.get("messageId"),
            "role": row.get("role"),
            "content": row.get("content"),
            "citations": row.get("citations", []),
            "answerSource": row.get("answerSource"),
            "retrievalStatus": row.get("retrievalStatus"),
            "warnings": row.get("warnings", []),
            "createdAt": row.get("createdAt").isoformat() if row.get("createdAt") else None,
        })
    return {"items": messages}


@router.post("/conversations/{conversation_id}/messages/stream")
async def stream(conversation_id: str, body: dict):
    container = get_container()
    client_request_id = str(body.get("clientRequestId") or "")
    question = str(body.get("question") or "").strip()
    user_context = body.get("userContext") or {}
    owner_id = int(user_context.get("userId") or 0)
    if not client_request_id or not question or owner_id <= 0:
        raise HTTPException(status_code=422, detail="缺少必要参数")

    conversation = await container.mongo.conversations.find_one({"_id": conversation_id})
    if not conversation or conversation.get("ownerUserId") != owner_id:
        raise HTTPException(status_code=404, detail="会话不存在")

    try:
        await begin_request(container, conversation_id, client_request_id, owner_id, question)
    except ConversationBusy as exc:
        raise HTTPException(status_code=409, detail=str(exc)) from exc
    except DuplicateRequest as exc:
        raise HTTPException(status_code=409, detail=str(exc)) from exc

    async def generator():
        async with aclosing(stream_answer(container, conversation_id, client_request_id, owner_id,
                                         question, user_context)) as events:
            # Servlet 需要尝试写入才能感知浏览器断开，模型等待期间也要保活。
            pending = asyncio.ensure_future(anext(events))
            try:
                while True:
                    done, _ = await asyncio.wait({pending}, timeout=2)
                    if not done:
                        yield ": ping\n\n"
                        continue
                    event = pending.result()
                    yield encode_sse(event)
                    pending = asyncio.ensure_future(anext(events))
            except StopAsyncIteration:
                pass
            finally:
                pending.cancel()
                with CancelScope(shield=True):
                    await asyncio.gather(pending, return_exceptions=True)

    return StreamingResponse(generator(), media_type="text/event-stream",
                             headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"})
