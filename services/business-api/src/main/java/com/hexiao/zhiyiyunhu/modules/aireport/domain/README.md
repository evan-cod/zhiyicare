# 报告业务流程与审核：领域模型

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `AiReport.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `ReportInput.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `ReportReview.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `AiReportRepository.java` | 应用所需的读写端口，独立于 MyBatis/Spring HTTP |

补充计划文件：`ReportReviewDecision.java`（CONFIRM/REJECT/REQUEST_SUPPLEMENT）、`ReportReviewStatus.java`（NOT_READY/PENDING/CONFIRMED/REJECTED/SUPPLEMENT_REQUIRED）。人工要求补充资料与 AI 执行 NEEDS_INPUT 分开建模；领域规则禁止审核自动变更护理计划。
