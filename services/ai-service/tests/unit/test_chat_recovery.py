"""聊天恢复切片的单元测试；Mongo 均为 fake/mock，不代表真实并发验收。"""
import asyncio
import unittest
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock, patch

from fastapi import HTTPException
from pymongo.errors import DuplicateKeyError

from zhiyi_ai.api.routes.chat import create_conversation, get_request_status
from zhiyi_ai.application.chat_recovery import recover_chat_requests
from zhiyi_ai.application.chat_service import (
    ConversationBusy,
    ConversationNotFound,
    DuplicateRequest,
    IdempotencyConflict,
    RequestLease,
    RequestLeaseLost,
    begin_request,
    complete_request,
    ensure_conversation,
    interrupt_request,
    release_request,
    renew_request,
    request_hash,
    stream_answer,
)

NOW = datetime(2026, 12, 5, tzinfo=timezone.utc)


def modified(count=1):
    return SimpleNamespace(modified_count=count)


def lease(conversation_id="conv", request_id="req_1", owner=7, worker="worker-old",
          fencing="fencing-old"):
    return RequestLease(conversation_id, request_id, owner, worker, fencing)


def request_row(lease_value, **overrides):
    row = {
        "_id": f"{lease_value.conversation_id}:{lease_value.client_request_id}",
        "conversationId": lease_value.conversation_id,
        "clientRequestId": lease_value.client_request_id,
        "ownerUserId": lease_value.owner_id,
        "question": "合成问题",
        "requestHash": request_hash("合成问题"),
        "workerId": lease_value.worker_id,
        "fencingToken": lease_value.fencing_token,
        "status": "RUNNING",
        "messageId": None,
        "createdAt": NOW - timedelta(seconds=10),
        "leaseExpiresAt": NOW + timedelta(seconds=60),
    }
    row.update(overrides)
    return row


def container():
    return SimpleNamespace(
        settings=SimpleNamespace(chat_lease_seconds=180, chat_heartbeat_seconds=3600,
                                 recovery_batch_size=100),
        mongo=SimpleNamespace(
            conversations=SimpleNamespace(),
            chat_requests=SimpleNamespace(),
            messages=SimpleNamespace(),
        ),
        chat=SimpleNamespace(complete=AsyncMock(), stream=AsyncMock()),
    )


class Cursor:
    def __init__(self, rows):
        self.rows = rows

    def sort(self, *_args):
        return self

    def limit(self, _limit):
        return self

    async def to_list(self, length=None):
        return list(self.rows[:length])


class StaticGraph:
    def __init__(self, answer, proceed=None):
        self.answer = answer
        self.proceed = proceed

    def astream(self, _state, stream_mode):
        self.stream_mode = stream_mode

        async def events():
            if self.proceed is not None:
                await self.proceed.wait()
            else:
                await asyncio.sleep(0)
            yield ("values", {
                "answer": self.answer,
                "answer_source": "GENERAL",
                "retrieval_status": "NOT_REQUESTED",
                "warnings": [],
                "finish_reason": "stop",
            })

        return events()


class RecoveryViewTests(unittest.IsolatedAsyncioTestCase):
    async def test_recovery_returns_three_states_without_sensitive_fields_or_model(self):
        for status in ("RUNNING", "COMPLETED", "INTERRUPTED"):
            with self.subTest(status=status):
                c = container()
                c.mongo.conversations.find_one = AsyncMock(return_value={
                    "_id": "conv", "ownerUserId": 7,
                })
                c.mongo.chat_requests.find_one = AsyncMock(return_value=request_row(
                    lease(), status=status,
                    messageId="assistant-1" if status == "COMPLETED" else None,
                    finishedAt=NOW if status != "RUNNING" else None,
                ))
                with patch("zhiyi_ai.api.routes.chat.get_container", return_value=c):
                    result = await get_request_status("conv", "req_1", 7)
                self.assertEqual(set(result), {
                    "conversationId", "clientRequestId", "status", "messageId",
                    "createdAt", "finishedAt",
                })
                self.assertEqual(result["status"], status)
                self.assertEqual(result["conversationId"], "conv")
                self.assertNotIn("question", result)
                self.assertNotIn("finalResponse", result)
                self.assertNotIn("fencingToken", result)
                c.chat.complete.assert_not_awaited()
                c.chat.stream.assert_not_awaited()

    async def test_recovery_hides_missing_cross_owner_and_cross_conversation_rows(self):
        scenarios = (
            (None, request_row(lease())),
            ({"_id": "conv", "ownerUserId": 8}, request_row(lease())),
            ({"_id": "conv", "ownerUserId": 7}, None),
            ({"_id": "conv", "ownerUserId": 7}, request_row(lease(), ownerUserId=8)),
            ({"_id": "conv", "ownerUserId": 7}, request_row(lease(), conversationId="other")),
        )
        for conversation, request in scenarios:
            with self.subTest(conversation=conversation, request=request):
                c = container()
                c.mongo.conversations.find_one = AsyncMock(return_value=conversation)
                c.mongo.chat_requests.find_one = AsyncMock(return_value=request)
                with patch("zhiyi_ai.api.routes.chat.get_container", return_value=c):
                    with self.assertRaises(HTTPException) as raised:
                        await get_request_status("conv", "req_1", 7)
                self.assertEqual(raised.exception.status_code, 404)


class EnsureAndBeginTests(unittest.IsolatedAsyncioTestCase):
    async def test_ensure_is_insert_only_and_does_not_reset_active_request(self):
        c = container()
        c.mongo.conversations.update_one = AsyncMock(return_value=modified())
        c.mongo.conversations.insert_one = AsyncMock()
        with patch("zhiyi_ai.api.routes.chat.get_container", return_value=c):
            await create_conversation({
                "conversationId": "42", "ownerUserId": 7, "title": "合成会话",
            })
        query, update = c.mongo.conversations.update_one.await_args.args
        self.assertEqual(query, {"_id": "42", "ownerUserId": 7})
        self.assertNotIn("$set", update)
        self.assertIsNone(update["$setOnInsert"]["activeRequest"])
        self.assertIsNone(update["$setOnInsert"]["activeRequestId"])
        self.assertTrue(c.mongo.conversations.update_one.await_args.kwargs["upsert"])
        c.mongo.conversations.insert_one.assert_not_awaited()

    async def test_ensure_cannot_take_over_another_owners_conversation(self):
        c = container()
        c.mongo.conversations.update_one = AsyncMock(side_effect=DuplicateKeyError("duplicate _id"))
        with self.assertRaises(ConversationNotFound):
            await ensure_conversation(c, "42", 7, "合成会话")

    async def test_begin_persists_future_lease_worker_fencing_and_hash(self):
        c = container()
        c.mongo.conversations.find_one = AsyncMock(return_value={"_id": "conv", "ownerUserId": 7})
        c.mongo.conversations.find_one_and_update = AsyncMock(return_value={"_id": "conv"})
        c.mongo.chat_requests.find_one = AsyncMock(return_value=None)
        c.mongo.chat_requests.insert_one = AsyncMock()

        result = await begin_request(c, "conv", "req_1", 7, "合成问题")

        stored = c.mongo.chat_requests.insert_one.await_args.args[0]
        self.assertGreater(stored["leaseExpiresAt"], stored["createdAt"])
        self.assertEqual(stored["workerId"], result.worker_id)
        self.assertEqual(stored["fencingToken"], result.fencing_token)
        self.assertEqual(stored["requestHash"], request_hash("合成问题"))
        self.assertEqual(stored["status"], "RUNNING")
        claim_query = c.mongo.conversations.find_one_and_update.await_args.args[0]
        self.assertEqual(claim_query["ownerUserId"], 7)
        self.assertIsNone(claim_query["activeRequestId"])
        self.assertIsNone(claim_query["activeRequest"])

    async def test_same_id_different_question_conflicts_and_existing_request_is_not_rerun(self):
        for question, expected in (("不同问题", IdempotencyConflict),
                                   ("原问题", DuplicateRequest)):
            with self.subTest(question=question):
                c = container()
                c.mongo.conversations.find_one = AsyncMock(return_value={"_id": "conv", "ownerUserId": 7})
                c.mongo.chat_requests.find_one = AsyncMock(return_value=request_row(
                    lease(), question="原问题", requestHash=request_hash("原问题"),
                ))
                c.mongo.chat_requests.insert_one = AsyncMock()
                c.mongo.conversations.find_one_and_update = AsyncMock()
                with self.assertRaises(expected):
                    await begin_request(c, "conv", "req_1", 7, question)
                c.mongo.chat_requests.insert_one.assert_not_awaited()
                c.mongo.conversations.find_one_and_update.assert_not_awaited()
                c.chat.complete.assert_not_awaited()
                c.chat.stream.assert_not_awaited()

    async def test_busy_claim_does_not_leave_an_idempotency_placeholder(self):
        c = container()
        c.mongo.conversations.find_one = AsyncMock(side_effect=[
            {"_id": "conv", "ownerUserId": 7},
            {"_id": "conv", "ownerUserId": 7, "activeRequestId": "other"},
        ])
        c.mongo.conversations.find_one_and_update = AsyncMock(return_value=None)
        c.mongo.chat_requests.find_one = AsyncMock(return_value=None)
        c.mongo.chat_requests.insert_one = AsyncMock()
        c.mongo.chat_requests.delete_one = AsyncMock()
        with self.assertRaises(ConversationBusy):
            await begin_request(c, "conv", "req_1", 7, "合成问题")
        c.mongo.chat_requests.delete_one.assert_awaited_once()


class LeaseAndCompletionTests(unittest.IsolatedAsyncioTestCase):
    async def test_renew_uses_worker_fencing_and_extends_real_lease(self):
        c = container()
        c.mongo.chat_requests.update_one = AsyncMock(return_value=modified())
        value = lease()
        renewed = await renew_request(c, value, NOW)
        self.assertTrue(renewed)
        query, update = c.mongo.chat_requests.update_one.await_args.args
        self.assertEqual(query["status"], "RUNNING")
        self.assertEqual(query["workerId"], "worker-old")
        self.assertEqual(query["fencingToken"], "fencing-old")
        self.assertEqual(query["leaseExpiresAt"], {"$gt": NOW})
        self.assertEqual(update["$set"]["leaseExpiresAt"], NOW + timedelta(seconds=180))

        c.mongo.chat_requests.update_one = AsyncMock(return_value=modified(0))
        self.assertFalse(await renew_request(c, value, NOW))

    async def test_complete_cas_then_projects_then_releases_with_fencing(self):
        c = container()
        c.mongo.chat_requests.update_one = AsyncMock(return_value=modified())
        c.mongo.messages.update_one = AsyncMock()
        c.mongo.conversations.update_one = AsyncMock(return_value=modified())
        value = lease()
        message_id = await complete_request(
            c, value, "合成问题", "合成回答", [{"documentId": 1, "sourceIndex": 1}],
            {"answerSource": "DOCUMENT", "retrievalStatus": "MATCHED", "warnings": []},
            "stop",
        )
        self.assertIsNotNone(message_id)
        query, update = c.mongo.chat_requests.update_one.await_args.args
        self.assertEqual(query["status"], "RUNNING")
        self.assertEqual(query["workerId"], value.worker_id)
        self.assertEqual(query["fencingToken"], value.fencing_token)
        self.assertIn("$gt", query["leaseExpiresAt"])
        final = update["$set"]["finalResponse"]
        self.assertEqual(update["$set"]["status"], "COMPLETED")
        self.assertEqual(final["messageId"], message_id)
        self.assertEqual(final["userContent"], "合成问题")
        self.assertEqual(final["assistantContent"], "合成回答")
        self.assertEqual(final["metadata"]["answerSource"], "DOCUMENT")
        self.assertEqual(len(final["messages"]), 2)

        self.assertEqual(c.mongo.messages.update_one.await_count, 2)
        for call in c.mongo.messages.update_one.await_args_list:
            self.assertIn("$setOnInsert", call.args[1])
            self.assertTrue(call.kwargs["upsert"])
        release_query, release_update = c.mongo.conversations.update_one.await_args.args
        self.assertEqual(release_query["activeRequestId"], value.client_request_id)
        self.assertEqual(release_query["activeRequestFencingToken"], value.fencing_token)
        self.assertEqual(release_update["$inc"], {"messageCount": 1})

    async def test_stream_rejects_lease_from_another_conversation_request_or_owner(self):
        c = container()
        for other in (lease(conversation_id="other"), lease(request_id="other"), lease(owner=8)):
            with self.subTest(lease=other), self.assertRaises(RequestLeaseLost):
                await anext(stream_answer(c, "conv", "req_1", 7, "合成问题", {}, other))
        c.chat.complete.assert_not_awaited()
        c.chat.stream.assert_not_awaited()

    async def test_terminal_cas_failure_has_no_messages_or_release(self):
        c = container()
        c.mongo.chat_requests.update_one = AsyncMock(return_value=modified(0))
        c.mongo.messages.update_one = AsyncMock()
        c.mongo.conversations.update_one = AsyncMock()
        result = await complete_request(c, lease(), "合成问题", "迟到回答", [], {})
        self.assertIsNone(result)
        c.mongo.messages.update_one.assert_not_awaited()
        c.mongo.conversations.update_one.assert_not_awaited()

    async def test_old_worker_release_filter_cannot_release_new_fencing(self):
        c = container()
        c.mongo.conversations.update_one = AsyncMock(return_value=modified(0))
        released = await release_request(c, lease(fencing="old-fencing"))
        self.assertFalse(released)
        query = c.mongo.conversations.update_one.await_args.args[0]
        self.assertEqual(query["activeRequestFencingToken"], "old-fencing")

    async def test_cancel_only_interrupts_same_worker_and_never_projects_partial_answer(self):
        c = container()
        c.mongo.chat_requests.update_one = AsyncMock(return_value=modified())
        c.mongo.conversations.update_one = AsyncMock(return_value=modified())
        c.mongo.messages.update_one = AsyncMock()
        self.assertTrue(await interrupt_request(c, lease()))
        query, update = c.mongo.chat_requests.update_one.await_args.args
        self.assertEqual(query["workerId"], "worker-old")
        self.assertEqual(query["fencingToken"], "fencing-old")
        self.assertEqual(update["$set"]["status"], "INTERRUPTED")
        self.assertIsNone(update["$set"]["messageId"])
        c.mongo.messages.update_one.assert_not_awaited()

        c.mongo.chat_requests.update_one = AsyncMock(return_value=modified(0))
        c.mongo.conversations.update_one.reset_mock()
        self.assertFalse(await interrupt_request(c, lease()))
        c.mongo.conversations.update_one.assert_not_awaited()

    async def test_stream_with_failed_terminal_cas_never_emits_done(self):
        c = container()
        c.mongo.chat_requests.update_one = AsyncMock(return_value=modified(0))
        c.mongo.messages.update_one = AsyncMock()
        c.mongo.conversations.update_one = AsyncMock()
        with patch("zhiyi_ai.application.chat_service.build_graph", return_value=StaticGraph("回答")):
            events = [event async for event in stream_answer(
                c, "conv", "req_1", 7, "合成问题", {}, lease(), history=[])]
        self.assertNotIn("done", [event["event"] for event in events])
        self.assertEqual(events[-1]["data"]["code"], "REQUEST_SUPERSEDED")
        c.mongo.messages.update_one.assert_not_awaited()
        c.mongo.conversations.update_one.assert_not_awaited()

    async def test_failed_heartbeat_stops_final_commit(self):
        c = container()
        c.settings.chat_heartbeat_seconds = 0
        c.mongo.chat_requests.update_one = AsyncMock()
        c.mongo.messages.update_one = AsyncMock()
        c.mongo.conversations.update_one = AsyncMock()
        renew_started = asyncio.Event()

        async def fail_renew(*_args):
            renew_started.set()
            return False

        with (
            patch("zhiyi_ai.application.chat_service.build_graph",
                  return_value=StaticGraph("回答", renew_started)),
            patch("zhiyi_ai.application.chat_service.renew_request",
                  AsyncMock(side_effect=fail_renew)) as renew,
        ):
            events = [event async for event in stream_answer(
                c, "conv", "req_1", 7, "合成问题", {}, lease(), history=[])]
        renew.assert_awaited()
        self.assertNotIn("done", [event["event"] for event in events])
        self.assertEqual(events[-1]["data"]["code"], "REQUEST_SUPERSEDED")
        c.mongo.chat_requests.update_one.assert_not_awaited()
        c.mongo.messages.update_one.assert_not_awaited()
        c.mongo.conversations.update_one.assert_not_awaited()


class RecoveryPassTests(unittest.IsolatedAsyncioTestCase):
    async def test_single_pass_interrupts_expired_and_repairs_terminal_projection(self):
        c = container()
        expired_lease = lease(request_id="expired")
        completed_lease = lease(request_id="completed", fencing="completed-fencing")
        expired = request_row(expired_lease, leaseExpiresAt=NOW - timedelta(seconds=1))
        final = {
            "messageId": "assistant-final",
            "userMessageId": "user-final",
            "userContent": "合成问题",
            "assistantContent": "完整回答",
            "citations": [],
            "metadata": {"answerSource": "GENERAL", "retrievalStatus": "EMPTY", "warnings": []},
            "createdAt": NOW,
        }
        completed = request_row(
            completed_lease, status="COMPLETED", messageId="assistant-final",
            finalResponse=final, finishedAt=NOW,
        )
        c.mongo.chat_requests.find = Mock(side_effect=lambda query: Cursor(
            [expired] if query.get("status") == "RUNNING" else [completed]))
        c.mongo.chat_requests.update_one = AsyncMock(return_value=modified())
        c.mongo.messages.update_one = AsyncMock()
        c.mongo.conversations.update_one = AsyncMock(return_value=modified())

        counts = await recover_chat_requests(c, now=NOW)

        self.assertEqual(counts["interrupted"], 1)
        self.assertEqual(counts["projected"], 1)
        self.assertEqual(counts["released"], 2)
        interrupt_query, interrupt_update = c.mongo.chat_requests.update_one.await_args.args
        self.assertEqual(interrupt_query["leaseExpiresAt"], expired["leaseExpiresAt"])
        self.assertEqual(interrupt_update["$set"]["status"], "INTERRUPTED")
        self.assertEqual(c.mongo.messages.update_one.await_count, 2)
        projected = [call.args[1]["$setOnInsert"] for call in c.mongo.messages.update_one.await_args_list]
        self.assertEqual([row["content"] for row in projected], ["合成问题", "完整回答"])
        release_queries = [call.args[0] for call in c.mongo.conversations.update_one.await_args_list]
        self.assertEqual(release_queries[0]["activeRequestFencingToken"], expired_lease.fencing_token)
        self.assertEqual(release_queries[1]["activeRequestFencingToken"], completed_lease.fencing_token)
        c.chat.complete.assert_not_awaited()
        c.chat.stream.assert_not_awaited()

    async def test_legacy_completed_document_reuses_existing_messages(self):
        c = container()
        legacy = request_row(
            lease(), status="COMPLETED", messageId="legacy-assistant", finishedAt=NOW,
            workerId=None, fencingToken=None,
        )
        legacy.pop("finalResponse", None)
        c.mongo.chat_requests.find = Mock(side_effect=lambda query: Cursor(
            [] if query.get("status") == "RUNNING" else [legacy]))
        c.mongo.messages.find_one = AsyncMock(return_value={
            "conversationId": "conv", "messageId": "legacy-assistant", "content": "旧回答",
        })
        c.mongo.messages.update_one = AsyncMock()
        c.mongo.conversations.update_one = AsyncMock(return_value=modified())

        counts = await recover_chat_requests(c, now=NOW)

        self.assertEqual(counts["projected"], 1)
        self.assertEqual(counts["released"], 1)
        c.mongo.messages.update_one.assert_not_awaited()
        release_query = c.mongo.conversations.update_one.await_args.args[0]
        self.assertIsNone(release_query["activeRequestFencingToken"])
        self.assertIsNone(release_query["activeRequest"])


if __name__ == "__main__":
    unittest.main()
