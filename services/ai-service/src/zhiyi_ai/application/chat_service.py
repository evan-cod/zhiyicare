"""会话与问答编排：幂等受理、租约续期、终态投影与流式事件。

同一会话同一时刻只允许一个进行中的提问。请求终态先以 worker/fencing CAS 落库，
再幂等投影消息，最后释放会话占用；进程在任意一步退出都可由恢复扫描继续收尾。
"""

from __future__ import annotations

import asyncio
import hashlib
import hmac
import json
import logging
import os
import socket
import uuid
from contextlib import aclosing, suppress
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import AsyncIterator, NoReturn

from anyio import CancelScope
from pymongo.errors import DuplicateKeyError

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.graphs.chat.graph import build_graph
from zhiyi_ai.graphs.chat.state import ChatState

logger = logging.getLogger(__name__)


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class ConversationBusy(RuntimeError):
    pass


class ConversationNotFound(RuntimeError):
    pass


class RequestNotFound(RuntimeError):
    pass


class DuplicateRequest(RuntimeError):
    pass


class IdempotencyConflict(DuplicateRequest):
    pass


class RequestLeaseLost(RuntimeError):
    pass


@dataclass(frozen=True)
class RequestLease:
    conversation_id: str
    client_request_id: str
    owner_id: int
    worker_id: str
    fencing_token: str


def request_hash(question: str) -> str:
    return hashlib.sha256(question.encode("utf-8")).hexdigest()


def _modified(result) -> bool:
    return bool(result is not None and getattr(result, "modified_count", 0) == 1)


def _new_lease(conversation_id: str, client_request_id: str, owner_id: int) -> RequestLease:
    process_id = f"{socket.gethostname()}:{os.getpid()}"
    return RequestLease(
        conversation_id=conversation_id,
        client_request_id=client_request_id,
        owner_id=owner_id,
        worker_id=f"{process_id}:{uuid.uuid4().hex}",
        fencing_token=uuid.uuid4().hex,
    )


def _request_filter(lease: RequestLease) -> dict:
    return {
        "conversationId": lease.conversation_id,
        "clientRequestId": lease.client_request_id,
        "ownerUserId": lease.owner_id,
    }


def _running_filter(lease: RequestLease, *, unexpired_at: datetime | None = None) -> dict:
    query = {
        **_request_filter(lease),
        "status": "RUNNING",
        "workerId": lease.worker_id,
        "fencingToken": lease.fencing_token,
    }
    if unexpired_at is not None:
        query["leaseExpiresAt"] = {"$gt": unexpired_at}
    return query


def _active_filter(lease: RequestLease) -> dict:
    # activeRequestId 是兼容旧文档的镜像；fencing 防止旧 worker 释放新请求。
    return {
        "_id": lease.conversation_id,
        "ownerUserId": lease.owner_id,
        "activeRequestId": lease.client_request_id,
        "activeRequestFencingToken": lease.fencing_token,
    }


def _active_fields(lease: RequestLease) -> dict:
    return {
        "activeRequestId": lease.client_request_id,
        "activeRequestFencingToken": lease.fencing_token,
        "activeRequestWorkerId": lease.worker_id,
        "activeRequest": {
            "requestId": lease.client_request_id,
            "workerId": lease.worker_id,
            "fencingToken": lease.fencing_token,
        },
    }


def _released_fields() -> dict:
    return {
        "activeRequestId": None,
        "activeRequestFencingToken": None,
        "activeRequestWorkerId": None,
        "activeRequest": None,
    }


def _same_question(existing: dict, question: str, digest: str) -> bool:
    stored_hash = existing.get("requestHash")
    if stored_hash:
        return hmac.compare_digest(str(stored_hash), digest)
    # 老请求只有原问题；不能因缺少 requestHash 而把不同问题当成重试。
    return existing.get("question") == question


def _raise_duplicate(existing: dict, owner_id: int, question: str, digest: str) -> NoReturn:
    if existing.get("ownerUserId") != owner_id:
        raise RequestNotFound("请求不存在")
    if not _same_question(existing, question, digest):
        raise IdempotencyConflict("同一请求标识对应了不同的问题")
    raise DuplicateRequest("这条问题已经提交，请查看请求状态")


async def ensure_conversation(container: Container, conversation_id: str, owner_id: int,
                              title: str | None = None) -> None:
    """按 Java ID + owner 幂等建会话；已有记录的正文和 activeRequest 均不重置。"""
    now = utcnow()
    initial = {
        "_id": conversation_id,
        "ownerUserId": owner_id,
        "title": (title or "新对话")[:200],
        "activeRequestId": None,
        "activeRequestFencingToken": None,
        "activeRequestWorkerId": None,
        "activeRequest": None,
        "messageCount": 0,
        "createdAt": now,
        "updatedAt": now,
    }
    try:
        await container.mongo.conversations.update_one(
            {"_id": conversation_id, "ownerUserId": owner_id},
            {"$setOnInsert": initial},
            upsert=True,
        )
    except DuplicateKeyError as exc:
        # 同 ID 不同 owner 的 upsert 会撞 _id 唯一键，绝不能改 owner 接管。
        raise ConversationNotFound("会话不存在") from exc


async def load_history(container: Container, conversation_id: str, turns: int) -> list[dict[str, str]]:
    cursor = container.mongo.messages.find({
        "conversationId": conversation_id, "completionStatus": {"$ne": "INTERRUPTED"},
    }).sort([("createdAt", -1), ("_id", -1)]).limit(turns * 2)
    rows = await cursor.to_list(length=turns * 2)
    rows.reverse()
    return [{"role": m["role"], "content": m["content"]} for m in rows if m.get("content")]


async def begin_request(container: Container, conversation_id: str, client_request_id: str,
                        owner_id: int, question: str) -> RequestLease:
    """持久化真实租约后原子领取会话；任何已有请求都不会再次调用模型。"""
    conversation = await container.mongo.conversations.find_one(
        {"_id": conversation_id, "ownerUserId": owner_id})
    if conversation is None:
        raise ConversationNotFound("会话不存在")

    digest = request_hash(question)
    existing = await container.mongo.chat_requests.find_one(
        {"conversationId": conversation_id, "clientRequestId": client_request_id})
    if existing is not None:
        _raise_duplicate(existing, owner_id, question, digest)

    lease = _new_lease(conversation_id, client_request_id, owner_id)
    now = utcnow()
    request = {
        **_request_filter(lease),
        "question": question,
        "requestHash": digest,
        "status": "RUNNING",
        "messageId": None,
        "workerId": lease.worker_id,
        "fencingToken": lease.fencing_token,
        "createdAt": now,
        "leaseExpiresAt": now + timedelta(seconds=container.settings.chat_lease_seconds),
    }
    try:
        await container.mongo.chat_requests.insert_one(request)
    except DuplicateKeyError as exc:
        existing = await container.mongo.chat_requests.find_one(
            {"conversationId": conversation_id, "clientRequestId": client_request_id})
        if existing is None:
            raise RequestNotFound("请求不存在") from exc
        _raise_duplicate(existing, owner_id, question, digest)

    try:
        claimed = await container.mongo.conversations.find_one_and_update(
            {
                "_id": conversation_id,
                "ownerUserId": owner_id,
                "activeRequestId": None,
                "activeRequest": None,
            },
            {"$set": {**_active_fields(lease), "updatedAt": now}},
        )
    except Exception:
        # 网络错误也可能发生在服务端领取之后，所以按 fencing 做一次补偿释放。
        await container.mongo.chat_requests.delete_one(_running_filter(lease))
        await container.mongo.conversations.update_one(
            _active_filter(lease), {"$set": {**_released_fields(), "updatedAt": utcnow()}})
        raise

    if claimed is None:
        # 未被受理的请求不留幂等占位，调用方可在会话空闲后安全重试同一标识。
        await container.mongo.chat_requests.delete_one(_running_filter(lease))
        active = await container.mongo.conversations.find_one(
            {"_id": conversation_id, "ownerUserId": owner_id})
        if active is None:
            raise ConversationNotFound("会话不存在")
        if active.get("activeRequestId") == client_request_id:
            raise DuplicateRequest("这条问题已经提交，请查看请求状态")
        raise ConversationBusy("该会话还有一条回答正在生成")
    return lease


async def renew_request(container: Container, lease: RequestLease,
                        now: datetime | None = None) -> bool:
    """仅当前 worker 且租约未过期时续租；失败调用方不得提交最终回答。"""
    current = now or utcnow()
    result = await container.mongo.chat_requests.update_one(
        _running_filter(lease, unexpired_at=current),
        {"$set": {
            "leaseExpiresAt": current + timedelta(seconds=container.settings.chat_lease_seconds),
            "heartbeatAt": current,
        }},
    )
    return _modified(result)


async def release_request(container: Container, lease: RequestLease,
                          *, completed: bool = False) -> bool:
    update = {"$set": {**_released_fields(), "updatedAt": utcnow()}}
    if completed:
        # 与 activeRequest 的实际释放绑定，恢复器重试不会重复累计。
        update["$inc"] = {"messageCount": 1}
    result = await container.mongo.conversations.update_one(_active_filter(lease), update)
    return _modified(result)


async def interrupt_request(container: Container, lease: RequestLease) -> bool:
    """协作取消只影响同一 worker；不保存任何部分回答。"""
    now = utcnow()
    result = await container.mongo.chat_requests.update_one(
        _running_filter(lease),
        {"$set": {
            "status": "INTERRUPTED",
            "messageId": None,
            "finishedAt": now,
            "interruptedReason": "CANCELLED",
        }},
    )
    if not _modified(result):
        return False
    await release_request(container, lease)
    return True


def _final_response(lease: RequestLease, question: str, answer: str,
                    citations: list[dict], metadata: dict, finish_reason: str | None,
                    finished_at: datetime) -> dict:
    user_message_id = uuid.uuid4().hex
    assistant_message_id = uuid.uuid4().hex
    user_created_at = finished_at
    assistant_created_at = utcnow()
    common = {
        "conversationId": lease.conversation_id,
        "ownerUserId": lease.owner_id,
        "requestId": lease.client_request_id,
        "completionStatus": "COMPLETED",
    }
    messages = [
        {
            **common,
            "messageId": user_message_id,
            "role": "user",
            "content": question,
            "createdAt": user_created_at,
        },
        {
            **common,
            "messageId": assistant_message_id,
            "role": "assistant",
            "content": answer,
            "citations": citations,
            **metadata,
            "createdAt": assistant_created_at,
        },
    ]
    return {
        "messageId": assistant_message_id,
        "userMessageId": user_message_id,
        "userContent": question,
        "assistantContent": answer,
        "citations": citations,
        "metadata": metadata,
        "finishReason": finish_reason,
        "createdAt": assistant_created_at,
        "messages": messages,
    }


def _messages_from_final_response(request: dict, final_response: dict) -> list[dict]:
    embedded = final_response.get("messages")
    if isinstance(embedded, list) and embedded:
        return embedded
    # 兼容只保存内容字段的 finalResponse，消息 ID 必须稳定以便重复投影。
    assistant_id = final_response.get("messageId") or request.get("messageId")
    if not assistant_id:
        return []
    user_id = final_response.get("userMessageId") or f"{assistant_id}-user"
    metadata = final_response.get("metadata") or {
        key: final_response[key]
        for key in ("answerSource", "retrievalStatus", "warnings")
        if key in final_response
    }
    created_at = final_response.get("createdAt") or request.get("finishedAt") or utcnow()
    common = {
        "conversationId": request["conversationId"],
        "ownerUserId": request["ownerUserId"],
        "requestId": request["clientRequestId"],
        "completionStatus": "COMPLETED",
    }
    return [
        {
            **common,
            "messageId": user_id,
            "role": "user",
            "content": final_response.get("userContent", request.get("question", "")),
            "createdAt": created_at,
        },
        {
            **common,
            "messageId": assistant_id,
            "role": "assistant",
            "content": final_response.get("assistantContent", final_response.get("answer", "")),
            "citations": final_response.get("citations", []),
            **metadata,
            "createdAt": created_at,
        },
    ]


async def project_final_response(container: Container, request: dict) -> int:
    """以 finalResponse 为唯一事实来源，用 $setOnInsert 幂等投影两条消息。"""
    final_response = request.get("finalResponse") or {}
    rows = _messages_from_final_response(request, final_response)
    for row in rows:
        message = dict(row)
        message.pop("_id", None)
        await container.mongo.messages.update_one(
            {"messageId": message["messageId"]},
            {"$setOnInsert": message},
            upsert=True,
        )
    return len(rows)


async def complete_request(container: Container, lease: RequestLease, question: str,
                           answer: str, citations: list[dict], metadata: dict,
                           finish_reason: str | None = None) -> str | None:
    """终态 CAS 成功后才允许投影；任一步失败都交由恢复扫描收尾。"""
    finished_at = utcnow()
    final_response = _final_response(
        lease, question, answer, citations, metadata, finish_reason, finished_at)
    message_id = final_response["messageId"]
    result = await container.mongo.chat_requests.update_one(
        _running_filter(lease, unexpired_at=finished_at),
        {"$set": {
            "status": "COMPLETED",
            "messageId": message_id,
            "finalResponse": final_response,
            "finishedAt": finished_at,
        }},
    )
    if not _modified(result):
        # 旧 worker 不能写消息，也不能释放可能已经被新请求取得的 activeRequest。
        return None

    request = {
        **_request_filter(lease),
        "question": question,
        "messageId": message_id,
        "finalResponse": final_response,
        "finishedAt": finished_at,
    }
    await project_final_response(container, request)
    await release_request(container, lease, completed=True)
    return message_id


async def _heartbeat(container: Container, lease: RequestLease, lost: asyncio.Event) -> None:
    try:
        while not lost.is_set():
            await asyncio.sleep(container.settings.chat_heartbeat_seconds)
            if not await renew_request(container, lease):
                lost.set()
                return
    except asyncio.CancelledError:
        raise
    except Exception:
        # 续租失败不能被视为“仍可提交”；租约到期后由恢复器标记中断。
        logger.exception("聊天请求续租失败")
        lost.set()


async def _stop_heartbeat(task: asyncio.Task | None) -> None:
    if task is None:
        return
    task.cancel()
    with suppress(asyncio.CancelledError):
        await task


def _lease_lost_event() -> dict:
    return {
        "event": "error",
        "data": {
            "code": "REQUEST_SUPERSEDED",
            "message": "请求已中断，请刷新后查看状态",
            "retryable": True,
        },
    }


async def stream_answer(container: Container, conversation_id: str, client_request_id: str,
                        owner_id: int, question: str, user_context: dict,
                        lease: RequestLease,
                        history: list[dict[str, str]] | None = None) -> AsyncIterator[dict]:
    """产出事件字典，由路由层编码为 SSE。

    事件顺序：accepted → stage* → delta* → citation* → done|error。
    每个连接最多一个 done 或 error；旧 worker 失去 CAS 时绝不发 done。
    """
    if (lease.conversation_id != conversation_id
            or lease.client_request_id != client_request_id
            or lease.owner_id != owner_id):
        raise RequestLeaseLost("请求租约与当前会话不匹配")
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
    lease_lost = asyncio.Event()
    heartbeat = asyncio.create_task(_heartbeat(container, lease, lease_lost))
    try:
        yield {"event": "accepted", "data": {"conversationId": conversation_id,
                                             "clientRequestId": client_request_id}}
        yield {"event": "stage", "data": {"stage": "routing", "label": "正在理解问题"}}
        if history is None:
            state.history = await load_history(
                container, conversation_id, container.settings.conversation_history_turns)
        async with aclosing(build_graph(container).astream(state, stream_mode=["values", "custom"])) as events:
            async for mode, event in events:
                if lease_lost.is_set():
                    raise RequestLeaseLost("聊天请求租约已失效")
                if mode == "values":
                    final_state = ChatState(**event)
                    continue
                if event["event"] == "delta":
                    sequence += 1
                    event["data"]["sequence"] = sequence
                yield event
    except (asyncio.CancelledError, GeneratorExit):
        with CancelScope(shield=True):
            await interrupt_request(container, lease)
        raise
    except RequestLeaseLost:
        yield _lease_lost_event()
        return
    except Exception:  # 任何节点异常都要以 error 事件收尾
        logger.exception("问答图执行失败")
        with CancelScope(shield=True):
            interrupted = await interrupt_request(container, lease)
        if interrupted:
            yield {"event": "error", "data": {"code": "AI_FAILURE",
                                              "message": "生成回答时出现错误，请重试",
                                              "retryable": True}}
        else:
            yield _lease_lost_event()
        return
    finally:
        await _stop_heartbeat(heartbeat)

    if lease_lost.is_set():
        yield _lease_lost_event()
        return

    answer = final_state.answer
    if not answer:
        with CancelScope(shield=True):
            await interrupt_request(container, lease)
        yield {"event": "error", "data": {"code": "AI_FAILURE", "message": "未生成有效回答，请重试",
                                          "retryable": True}}
        return

    citations = [{"documentId": c.document_id, "documentTitle": c.document_title,
                  "documentVersion": c.document_version, "section": c.section,
                  "chunkId": c.chunk_id, "snippet": c.snippet,
                  "sourceIndex": final_state.retrieved.index(c) + 1}
                 for c in final_state.citations]
    metadata = {"answerSource": final_state.answer_source,
                "retrievalStatus": final_state.retrieval_status,
                "warnings": final_state.warnings}

    # 终态 CAS、消息投影、activeRequest 释放都在 done 之前完成。
    with CancelScope(shield=True):
        message_id = await complete_request(container, lease, question, answer, citations,
                                            metadata, final_state.finish_reason)
    if message_id is None:
        yield _lease_lost_event()
        return
    if sequence == 0:
        yield {"event": "delta", "data": {"text": answer, "sequence": 1}}
    for citation in citations:
        yield {"event": "citation", "data": citation}
    payload = {"messageId": message_id, "finishReason": final_state.finish_reason,
               **metadata}
    yield {"event": "done", "data": payload}


def encode_sse(event: dict) -> str:
    return f"event: {event['event']}\ndata: {json.dumps(event['data'], ensure_ascii=False)}\n\n"
