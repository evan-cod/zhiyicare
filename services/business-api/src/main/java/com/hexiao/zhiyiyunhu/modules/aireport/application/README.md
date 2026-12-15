# 报告业务流程与审核：应用用例

| 文件 | 职责 |
|---|---|
| `ReportService.java` | 报告、不可变输入、修订、提交/重试/取消、版本化审核、数据范围与附件摘要快照 |
| `ReportSubmissionPort.java` | AI 提交端口；只含作业坐标、手工输入、指标和完整附件描述符 |
| `AiServiceReportSubmission.java` | 把端口载荷映射到 Python 内部契约，不内联附件或老人身份字段 |
| `SubmissionDispatcher.java` | 事务外投递 outbox；丢弃旧修订/取消任务，不长时间持有数据库事务 |
| `SubmissionStateService.java` | outbox 条件领取、持久租约、owner + version fencing、退避和终态推进 |
| `ReportFileAccessService.java` | 按报告当前修订、attempt、幂等键、附件绑定和 SHA-256 签发/校验短期授权并流式读取 |
| `ReportFileAccessHandler.java` | 浏览器私有附件下载的报告权限与老人数据范围检查 |
| `ReportCallbackService.java` | 回调去重、旧坐标拦截、结果版本隔离、附件来源质量门和审核状态投影 |
| `ReportReconciliationService.java` | 当前作业主动对账、终态结果导入、进度坐标复核和远端取消 |

报告结果坐标为 `reportId + inputRevision + attempt + resultVersion`。审核结论不自动修改护理计划；重复或迟到回调不能把已审核版本退回 PENDING。
