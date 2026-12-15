"""聊天请求的单轮恢复与可选周期入口。

恢复只做状态补偿和终态投影，不重新运行 LangGraph 或调用模型，也不使用
Mongo 多文档事务。lifespan 可直接调用 recover_chat_requests(container)。
"""

from __future__ import annotations

import asyncio
import logging
from datetime import datetime

from zhiyi_ai.application.chat_service import (
    RequestLease,
    project_final_response,
    release_request,
    utcnow,
)
from zhiyi_ai.application.dependencies import Container

logger = logging.getLogger(__name__)


def _request_key(request: dict) -> dict:
    if request.get("_id") is not None:
        return {"_id": request["_id"]}
    return {
        "conversationId": request["conversationId"],
        "clientRequestId": request["clientRequestId"],
    }


def _lease(request: dict) -> RequestLease | None:
    if not request.get("workerId") or not request.get("fencingToken"):
        return None
    return RequestLease(
        conversation_id=str(request["conversationId"]),
        client_request_id=str(request["clientRequestId"]),
        owner_id=int(request["ownerUserId"]),
        worker_id=str(request["workerId"]),
        fencing_token=str(request["fencingToken"]),
    )


async def _release_legacy(container: Container, request: dict, *, completed: bool) -> bool:
    """释放没有 fencing 的旧请求；新请求有 fencing，因此不会被旧恢复误释放。"""
    query = {
        "_id": request["conversationId"],
        "ownerUserId": request["ownerUserId"],
        "activeRequestId": request["clientRequestId"],
        "activeRequestFencingToken": None,
        "activeRequest": None,
    }
    update = {
        "$set": {
            "activeRequestId": None,
            "activeRequestFencingToken": None,
            "activeRequestWorkerId": None,
            "activeRequest": None,
            "updatedAt": utcnow(),
        },
    }
    if completed:
        update["$inc"] = {"messageCount": 1}
    result = await container.mongo.conversations.update_one(query, update)
    return bool(result is not None and getattr(result, "modified_count", 0) == 1)


async def _release(container: Container, request: dict) -> bool:
    lease = _lease(request)
    if lease is not None:
        return await release_request(
            container, lease, completed=request.get("status") == "COMPLETED")
    return await _release_legacy(
        container, request, completed=request.get("status") == "COMPLETED")


async def _legacy_projected(container: Container, request: dict) -> bool:
    """兼容已有 messageId/messages 的旧 COMPLETED 文档，不重复插入历史消息。"""
    embedded = request.get("messages")
    if isinstance(embedded, list) and embedded:
        await project_final_response(container, {
            **request,
            "finalResponse": {"messages": embedded},
        })
        return True

    message_id = request.get("messageId")
    if message_id:
        existing = await container.mongo.messages.find_one({
            "conversationId": request["conversationId"],
            "messageId": message_id,
        })
        if existing is not None:
            return True

    # 某些过渡版本把最终内容直接放在请求上；有完整内容时可构造稳定投影。
    answer = request.get("assistantContent", request.get("answer"))
    if message_id and answer is not None:
        await project_final_response(container, {
            **request,
            "finalResponse": {
                "messageId": message_id,
                "userMessageId": request.get("userMessageId") or f"{message_id}-user",
                "userContent": request.get("question", ""),
                "assistantContent": answer,
                "citations": request.get("citations", []),
                "metadata": request.get("metadata") or {
                    key: request[key]
                    for key in ("answerSource", "retrievalStatus", "warnings")
                    if key in request
                },
                "createdAt": request.get("finishedAt"),
            },
        })
        return True

    # 老文档已经终态但既没有 finalResponse，也找不到最终消息时不能编造回答。
    return not message_id and not request.get("question")


async def _batch(container: Container, query: dict, limit: int,
                 sort: list[tuple[str, int]]) -> list[dict]:
    cursor = container.mongo.chat_requests.find(query).sort(sort).limit(limit)
    return await cursor.to_list(length=limit)


async def recover_chat_requests(container: Container, *, now: datetime | None = None,
                                batch_size: int | None = None) -> dict[str, int]:
    """执行一轮有界恢复。

    1. 将租约确实仍为过期的 RUNNING 请求 CAS 为 INTERRUPTED；
    2. 对 COMPLETED 重放幂等消息投影，并释放遗留 activeRequest；
    3. 对 INTERRUPTED 只释放占用，不保存部分回答。

    返回的是本轮处理计数，不代表真实 Mongo 并发或故障注入验收。
    """
    current = now or utcnow()
    limit = batch_size or container.settings.recovery_batch_size
    counts = {"interrupted": 0, "projected": 0, "released": 0, "deferred": 0, "errors": 0}

    expired = await _batch(
        container,
        {"status": "RUNNING", "leaseExpiresAt": {"$lte": current}},
        limit,
        [("leaseExpiresAt", 1)],
    )
    for request in expired:
        try:
            # leaseExpiresAt 等值条件防止扫描后、更新前的续租被覆盖。
            query = {
                **_request_key(request),
                "status": "RUNNING",
                "leaseExpiresAt": request.get("leaseExpiresAt"),
            }
            result = await container.mongo.chat_requests.update_one(
                query,
                {"$set": {
                    "status": "INTERRUPTED",
                    "messageId": None,
                    "finishedAt": current,
                    "interruptedReason": "LEASE_EXPIRED",
                }},
            )
            if getattr(result, "modified_count", 0) != 1:
                continue
            counts["interrupted"] += 1
            interrupted = {**request, "status": "INTERRUPTED"}
            if await _release(container, interrupted):
                counts["released"] += 1
        except asyncio.CancelledError:
            raise
        except Exception:
            counts["errors"] += 1
            logger.exception("恢复过期聊天请求失败: %s", _request_key(request))

    terminal = await _batch(
        container,
        {"status": {"$in": ["COMPLETED", "INTERRUPTED"]}},
        limit,
        [("finishedAt", -1)],
    )
    for request in terminal:
        try:
            if request.get("status") == "COMPLETED":
                if request.get("finalResponse"):
                    await project_final_response(container, request)
                    counts["projected"] += 1
                elif await _legacy_projected(container, request):
                    counts["projected"] += 1
                else:
                    counts["deferred"] += 1
                    continue
            if await _release(container, request):
                counts["released"] += 1
        except asyncio.CancelledError:
            raise
        except Exception:
            counts["errors"] += 1
            logger.exception("修复聊天终态投影失败: %s", _request_key(request))
    return counts


async def maintain_chat_recovery(container: Container) -> None:
    """可选 lifespan 周期任务；每一轮仍有界，异常不会终止后续恢复。"""
    while True:
        try:
            await recover_chat_requests(container)
        except asyncio.CancelledError:
            raise
        except Exception:
            logger.exception("聊天请求恢复轮次失败")
        await asyncio.sleep(container.settings.chat_recovery_interval_seconds)
