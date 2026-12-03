"""MongoDB 适配：会话、请求、作业、结果与回调记录。

索引在启动时确保存在；唯一索引是并发去重与幂等的第一道防线。
"""

from __future__ import annotations

import logging
from datetime import datetime, timezone

from pymongo import ASCENDING, DESCENDING, IndexModel
from pymongo.asynchronous.mongo_client import AsyncMongoClient
from pymongo.errors import PyMongoError

from zhiyi_ai.core.settings import Settings

logger = logging.getLogger(__name__)


class MongoStore:
    def __init__(self, settings: Settings) -> None:
        self._client = AsyncMongoClient(settings.mongo_uri, serverSelectionTimeoutMS=4000)
        self._db = self._client[settings.mongo_db]

    @property
    def conversations(self):
        return self._db["conversations"]

    @property
    def chat_requests(self):
        return self._db["chat_requests"]

    @property
    def messages(self):
        return self._db["messages"]

    @property
    def ai_jobs(self):
        return self._db["ai_jobs"]

    @property
    def report_results(self):
        return self._db["report_results"]

    @property
    def knowledge_ingestions(self):
        return self._db["knowledge_ingestions"]

    @property
    def callback_deliveries(self):
        return self._db["callback_deliveries"]

    async def ping(self) -> bool:
        try:
            await self._client.admin.command("ping")
            return True
        except PyMongoError as exc:
            logger.warning("Mongo 不可用: %s", exc)
            return False

    async def ensure_indexes(self) -> None:
        await self.conversations.create_indexes([
            IndexModel([("ownerUserId", ASCENDING), ("updatedAt", DESCENDING)]),
        ])
        # 同一会话内同一 clientRequestId 唯一：浏览器重试不会重复计费
        await self.chat_requests.create_indexes([
            IndexModel([("conversationId", ASCENDING), ("clientRequestId", ASCENDING)], unique=True),
            IndexModel([("ownerUserId", ASCENDING), ("createdAt", DESCENDING)]),
        ])
        await self.messages.create_indexes([
            IndexModel([("conversationId", ASCENDING), ("createdAt", ASCENDING)]),
        ])
        await self.ai_jobs.create_indexes([
            IndexModel([("idempotencyKey", ASCENDING)], unique=True),
            IndexModel([("status", ASCENDING), ("createdAt", ASCENDING)]),
            IndexModel([("businessId", ASCENDING), ("inputRevision", ASCENDING), ("attempt", ASCENDING)]),
        ])
        await self.report_results.create_indexes([
            IndexModel([("jobId", ASCENDING), ("resultVersion", ASCENDING)], unique=True),
        ])
        await self.knowledge_ingestions.create_indexes([
            IndexModel([("idempotencyKey", ASCENDING)], unique=True),
            IndexModel([("documentId", ASCENDING), ("documentVersion", ASCENDING)]),
        ])
        await self.callback_deliveries.create_indexes([
            IndexModel([("eventId", ASCENDING)], unique=True),
            IndexModel([("status", ASCENDING), ("nextRetryAt", ASCENDING)]),
        ])
        logger.info("Mongo 索引已确认")

    async def close(self) -> None:
        await self._client.close()


def utcnow() -> datetime:
    return datetime.now(timezone.utc)
