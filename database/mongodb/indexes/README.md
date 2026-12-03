# MongoDB 索引计划

计划文件：conversations.json、messages.json、chat_requests.json、ai_jobs.json、job_attempts.json、report_results.json、knowledge_ingestions.json、callback_deliveries.json。

关键唯一索引：jobs 的 idempotencyKey；report_results 的 jobId + resultVersion；callback_deliveries 的 eventId；messages 的 conversationId + messageId。请求去重使用独立 chat_requests，以 conversationId + clientRequestId 唯一，不能让一问一答因同 requestId 冲突。

扫描索引覆盖 status + leaseExpiresAt、deliveryStatus + nextRetryAt；历史查询覆盖 ownerUserId + updatedAt、conversationId + createdAt + id。

不要对业务结果直接设置 TTL。删除/留存策略确认后才为临时数据加 TTL，并防止先删结果后仍有业务引用。
