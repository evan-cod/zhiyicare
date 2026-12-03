"""会话与流式问答。

浏览器不会直接访问这里；Java 校验用户权限后转发，并携带 userContext。
"""

from __future__ import annotations

import logging
import uuid

from fastapi import APIRouter, HTTPException
from fastapi.responses import StreamingResponse

from zhiyi_ai.application.chat_service import (
    ConversationBusy, DuplicateRequest, begin_request, encode_sse, load_history, stream_answer,
)
from zhiyi_ai.application.dependencies import get_container

logger = logging.getLogger(__name__)
router = APIRouter(prefix="/internal/v1", tags=["chat"])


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
        .sort("createdAt", 1).limit(limit)
    messages = []
    for row in await cursor.to_list(length=limit):
        messages.append({
            "messageId": row.get("messageId"),
            "role": row.get("role"),
            "content": row.get("content"),
            "citations": row.get("citations", []),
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

    history = await load_history(container, conversation_id,
                                 container.settings.conversation_history_turns)

    async def generator():
        async for event in stream_answer(container, conversation_id, client_request_id, owner_id,
                                         question, user_context, history):
            yield encode_sse(event)

    return StreamingResponse(generator(), media_type="text/event-stream",
                             headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"})
