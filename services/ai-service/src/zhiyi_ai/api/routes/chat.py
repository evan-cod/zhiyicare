"""会话、流式问答与只读恢复查询。

浏览器不会直接访问这里；Java 校验用户权限后转发，并携带 userContext/ownerUserId。
"""

from __future__ import annotations

import asyncio
import re
from contextlib import aclosing

from anyio import CancelScope
from fastapi import APIRouter, HTTPException, Path, Query
from fastapi.responses import StreamingResponse

from zhiyi_ai.application.chat_service import (
    ConversationBusy,
    ConversationNotFound,
    DuplicateRequest,
    IdempotencyConflict,
    RequestNotFound,
    begin_request,
    encode_sse,
    ensure_conversation,
    stream_answer,
)
from zhiyi_ai.application.dependencies import get_container
from zhiyi_ai.graphs.chat.policies import (
    ASSISTANT_DESCRIPTION, ASSISTANT_NAME, MAX_QUESTION_CHARS,
)

router = APIRouter(prefix="/internal/v1", tags=["chat"])
CLIENT_REQUEST_ID = re.compile(r"^[A-Za-z0-9_-]{1,64}$")


def _not_found(message: str = "会话不存在") -> HTTPException:
    return HTTPException(status_code=404, detail=message)


def _iso(value):
    return value.isoformat() if value else None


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
    try:
        owner_id = int(body.get("ownerUserId") or 0)
    except (TypeError, ValueError) as exc:
        raise HTTPException(status_code=422, detail="ownerUserId 格式不正确") from exc
    conversation_id = str(body.get("conversationId") or "").strip()
    if owner_id <= 0:
        raise HTTPException(status_code=422, detail="缺少 ownerUserId")
    if not conversation_id or len(conversation_id) > 128:
        raise HTTPException(status_code=422, detail="缺少 Java conversationId")
    try:
        await ensure_conversation(container, conversation_id, owner_id,
                                  str(body.get("title") or "新对话"))
    except ConversationNotFound as exc:
        raise _not_found() from exc
    return {"conversationId": conversation_id}


@router.get("/conversations/{conversation_id}/messages")
async def list_messages(conversation_id: str, ownerUserId: int, limit: int = 50):
    container = get_container()
    conversation = await container.mongo.conversations.find_one({"_id": conversation_id})
    if not conversation or conversation.get("ownerUserId") != ownerUserId:
        raise _not_found()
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
            "createdAt": _iso(row.get("createdAt")),
        })
    return {"items": messages}


@router.get("/conversations/{conversation_id}/requests/{client_request_id}")
async def get_request_status(
        conversation_id: str,
        client_request_id: str = Path(min_length=1, max_length=64,
                                      pattern=r"^[A-Za-z0-9_-]+$"),
        ownerUserId: int = Query(gt=0)):
    """只读持久状态；会话和请求任一 owner/conversationId 不符都统一 404。"""
    if not CLIENT_REQUEST_ID.fullmatch(client_request_id):
        raise HTTPException(status_code=422, detail="clientRequestId 格式不正确")
    container = get_container()
    conversation = await container.mongo.conversations.find_one({
        "_id": conversation_id,
        "ownerUserId": ownerUserId,
    })
    if (conversation is None
            or conversation.get("ownerUserId") != ownerUserId
            or str(conversation.get("_id", conversation_id)) != conversation_id):
        raise _not_found()
    request = await container.mongo.chat_requests.find_one({
        "conversationId": conversation_id,
        "clientRequestId": client_request_id,
        "ownerUserId": ownerUserId,
    })
    if (request is None
            or request.get("ownerUserId") != ownerUserId
            or request.get("conversationId") != conversation_id
            or request.get("clientRequestId") != client_request_id):
        raise _not_found("请求不存在")
    final_response = request.get("finalResponse") or {}
    return {
        "conversationId": conversation_id,
        "clientRequestId": client_request_id,
        "status": request.get("status"),
        "messageId": final_response.get("messageId") or request.get("messageId"),
        "createdAt": _iso(request.get("createdAt")),
        "finishedAt": _iso(request.get("finishedAt")),
    }


@router.post("/conversations/{conversation_id}/messages/stream")
async def stream(conversation_id: str, body: dict):
    container = get_container()
    client_request_id = str(body.get("clientRequestId") or "")
    question = str(body.get("question") or "").strip()
    user_context = body.get("userContext") or {}
    try:
        owner_id = int(user_context.get("userId") or 0)
    except (TypeError, ValueError) as exc:
        raise HTTPException(status_code=422, detail="userId 格式不正确") from exc
    if not CLIENT_REQUEST_ID.fullmatch(client_request_id) or not question or owner_id <= 0:
        raise HTTPException(status_code=422, detail="缺少必要参数或 clientRequestId 格式不正确")
    if len(question) > MAX_QUESTION_CHARS:
        raise HTTPException(status_code=422, detail=f"问题不能超过 {MAX_QUESTION_CHARS} 个字符")

    conversation = await container.mongo.conversations.find_one({"_id": conversation_id})
    if not conversation or conversation.get("ownerUserId") != owner_id:
        raise _not_found()

    try:
        lease = await begin_request(container, conversation_id, client_request_id, owner_id, question)
    except ConversationNotFound as exc:
        raise _not_found() from exc
    except RequestNotFound as exc:
        raise _not_found("请求不存在") from exc
    except IdempotencyConflict as exc:
        raise HTTPException(status_code=409, detail=f"IDEMPOTENCY_CONFLICT: {exc}") from exc
    except DuplicateRequest as exc:
        raise HTTPException(status_code=409, detail=str(exc)) from exc
    except ConversationBusy as exc:
        raise HTTPException(status_code=409, detail=f"CONVERSATION_BUSY: {exc}") from exc

    async def generator():
        async with aclosing(stream_answer(container, conversation_id, client_request_id, owner_id,
                                         question, user_context, lease=lease)) as events:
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
