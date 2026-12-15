"""真实 MongoDB 原子性检查；只在显式提供测试 URI 时运行，全部使用独立合成数据库。"""

from __future__ import annotations

import asyncio
import os
import unittest
import uuid
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace

from zhiyi_ai.application.chat_recovery import recover_chat_requests
from zhiyi_ai.application.chat_service import (
    ConversationBusy,
    DuplicateRequest,
    begin_request,
    complete_request,
    ensure_conversation,
)
from zhiyi_ai.application.report_jobs import ReportJobService
from zhiyi_ai.core.settings import Settings
from zhiyi_ai.infrastructure.mongo.client import MongoStore


class FakeJava:
    def __init__(self):
        self.calls = []

    async def post(self, path, body=None):
        self.calls.append((path, body))
        return {"accepted": True}


class MongoRecoveryIntegrationTest(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.uri = os.environ.get("ZYAI_TEST_MONGO_URI")
        if not self.uri:
            self.skipTest("ZYAI_TEST_MONGO_URI is not configured")
        self.database = "zyyh_synthetic_it_" + uuid.uuid4().hex
        self.settings = Settings(mongo_uri=self.uri, mongo_db=self.database)
        self.mongo = MongoStore(self.settings)
        if not await self.mongo.ping():
            await self.mongo.close()
            self.skipTest("configured MongoDB is unavailable")
        await self.mongo.ensure_indexes()
        self.java = FakeJava()
        self.container = SimpleNamespace(settings=self.settings, mongo=self.mongo, java=self.java)

    async def asyncTearDown(self):
        if hasattr(self, "mongo"):
            await self.mongo._client.drop_database(self.database)
            await self.mongo.close()

    async def test_chat_single_claim_recovery_and_old_worker_fencing(self):
        await ensure_conversation(self.container, "conversation-it", 7, "合成会话")
        lease = await begin_request(
            self.container, "conversation-it", "request_A-1", 7, "合成问题")
        with self.assertRaises(ConversationBusy):
            await begin_request(self.container, "conversation-it", "request_A-2", 7, "另一问题")
        with self.assertRaises(DuplicateRequest):
            await begin_request(self.container, "conversation-it", "request_A-1", 7, "合成问题")

        message_id = await complete_request(
            self.container, lease, "合成问题", "合成回答", [], {"answerSource": "GENERAL"})
        self.assertIsNotNone(message_id)
        await recover_chat_requests(self.container)
        self.assertEqual(2, await self.mongo.messages.count_documents({}))
        self.assertEqual(1, await self.mongo.messages.count_documents({"messageId": message_id}))

        expired = await begin_request(
            self.container, "conversation-it", "request_A-3", 7, "会中断的问题")
        await self.mongo.chat_requests.update_one(
            {"conversationId": "conversation-it", "clientRequestId": "request_A-3"},
            {"$set": {"leaseExpiresAt": datetime.now(timezone.utc) - timedelta(seconds=1)}},
        )
        recovered = await recover_chat_requests(self.container)
        self.assertGreaterEqual(recovered["interrupted"], 1)
        late_message = await complete_request(
            self.container, expired, "会中断的问题", "旧执行者迟到回答", [], {})
        self.assertIsNone(late_message)
        self.assertEqual(2, await self.mongo.messages.count_documents({}))
        request = await self.mongo.chat_requests.find_one(
            {"conversationId": "conversation-it", "clientRequestId": "request_A-3"})
        self.assertEqual("INTERRUPTED", request["status"])
        self.assertIsNotNone(request["leaseExpiresAt"].tzinfo)

    async def test_legacy_result_backfills_missing_coordinates_without_replacing_content(self):
        from zhiyi_ai.callbacks.java_callbacks import report_result_digest

        service = ReportJobService(self.container)
        original = {"summary": "旧版完整合成摘要", "abnormalItems": [], "needsInput": []}
        job = {
            "jobId": "legacy-it", "idempotencyKey": "legacy-it", "businessId": 91,
            "inputRevision": 2, "attempt": 1, "status": "SUCCEEDED", "resultVersion": 1,
            "finishedAt": datetime.now(timezone.utc),
        }
        await self.mongo.ai_jobs.insert_one(job)
        await self.mongo.report_results.insert_one({
            "jobId": "legacy-it", "reportId": 91, "attempt": 1, "resultVersion": 1,
            "result": original, "createdAt": datetime.now(timezone.utc),
        })

        self.assertTrue(await service.project_terminal(job))

        row = await self.mongo.report_results.find_one({"jobId": "legacy-it", "resultVersion": 1})
        self.assertEqual(2, row["inputRevision"])
        self.assertEqual("SUCCEEDED", row["status"])
        self.assertEqual(report_result_digest(original), row["resultDigest"])
        self.assertEqual(original, row["result"])

    async def test_report_atomic_claim_and_stale_fencing_cannot_write_result(self):
        first = ReportJobService(self.container, instance_id="worker-one")
        second = ReportJobService(self.container, instance_id="worker-two")
        accepted = await first.accept({
            "reportId": 91, "inputRevision": 2, "attempt": 1,
            "idempotencyKey": "report:91:r2:a1", "manualText": "合成输入", "metrics": [], "files": [],
        })
        job_id = accepted[0]["jobId"]
        claims = await asyncio.gather(first.claim(job_id), second.claim(job_id))
        claimed = next((claim for claim in claims if claim is not None), None)
        self.assertIsNotNone(claimed)
        self.assertEqual(1, sum(claim is not None for claim in claims))

        await self.mongo.ai_jobs.update_one(
            {"jobId": job_id},
            {"$set": {"leaseExpiresAt": datetime.now(timezone.utc) - timedelta(seconds=1)}},
        )
        replacement = await (second if claimed["leaseOwner"].startswith("worker-one") else first).claim(job_id)
        self.assertIsNotNone(replacement)
        self.assertGreater(replacement["fencingToken"], claimed["fencingToken"])

        outcome = {"summary": "合成摘要", "abnormalItems": [], "needsInput": []}
        self.assertFalse(await first.complete(claimed, "SUCCEEDED", outcome))
        self.assertEqual(0, await self.mongo.report_results.count_documents({}))
        replacement_service = second if replacement["leaseOwner"].startswith("worker-two") else first
        self.assertTrue(await replacement_service.complete(replacement, "SUCCEEDED", outcome))
        self.assertEqual(1, await self.mongo.report_results.count_documents({}))
        self.assertEqual(1, await self.mongo.callback_deliveries.count_documents({}))
        job = await self.mongo.ai_jobs.find_one({"jobId": job_id})
        self.assertEqual("SUCCEEDED", job["status"])
        self.assertEqual("DELIVERED", job["syncStatus"])


if __name__ == "__main__":
    unittest.main()
