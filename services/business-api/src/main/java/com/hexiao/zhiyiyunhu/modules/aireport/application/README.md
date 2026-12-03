# 报告业务流程与审核：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `AiReportApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `AiReportQueryService.java` | 读取和数据范围过滤 |
| `AiReportAssembler.java` | 领域/查询视图与 DTO 转换 |

报告归属、输入版本、审核及执行状态投影；通过 IntegrationApi 登记提交，通过 FileAccessApi 校验文件。

已确认审核流程：主管确认、驳回或要求补充资料；任何审核动作均不自动修改护理计划。计划细分文件 `ReviewReportUseCase.java`（角色/版本/状态校验、审核与审计同事务）、`CreateReportRevisionUseCase.java`（补充输入新版本与历史关联）。重复分析回调不能将已经审核的版本退回 PENDING。
