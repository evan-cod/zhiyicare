# AI 服务：callbacks

`java_callbacks.py` 实现报告回调的持久投递：

- 事件 ID 由 `jobId + resultVersion + status` 确定性生成，Java 收件箱按事件去重。
- 回调体包含执行坐标、摘要、异常项、补充输入、warnings、sourceReferences 和 modelMetadata。
- `callback_deliveries` 保存租约、退避、投递状态和响应，不保存文件 grant。
- 网络/5xx 与确定性 4xx 分开处理；终态结果保留在 `ai_jobs.terminalOutcome`，恢复器可幂等补建投递。

后台接入位于 `application/report_recovery.py` 和应用 lifespan，不再把 `retry_pending` 视为未接线的孤立函数。
