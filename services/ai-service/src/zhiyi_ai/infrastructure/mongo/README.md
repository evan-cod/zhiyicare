# AI 服务：infrastructure/mongo

`client.py` 使用 `AsyncMongoClient` 管理连接、数据库集合、健康检查和索引生命周期，并设置 `tz_aware=True`，确保读回时间可与 UTC aware datetime 安全比较。启动时索引创建失败会阻止服务以不完整约束继续运行。

集合职责：
- `conversations` / `messages` / `chat_requests`：本人会话、消息投影和权威请求状态。
- `ai_jobs` / `report_results`：报告权威作业、租约/fencing/terminalOutcome 和结果投影。
- `callback_deliveries`：持久回调租约、退避和投递状态。
- 知识集合：版本索引任务、执行状态和对账信息。

条件原子更新和恢复规则位于 `application/chat_service.py`、`chat_recovery.py`、`report_jobs.py`、`report_recovery.py`；Mongo 不是多文档事务库，因此权威单文档先落终态，其他集合按幂等投影补偿。真实数据库验证见 `tests/integration/test_mongo_recovery.py`。
