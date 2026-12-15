# 报告业务流程与审核：HTTP 边界

`ReportController.java` 实现 `/api/v1/reports` 的列表/创建/详情、DRAFT 输入保存、显式修订、提交/重试/取消、进度/结果和审核历史。每个入口先校验 report 权限，再由 application 执行老人数据范围和状态机。

审核接受四个 expected 坐标，query 与 body 的兼容映射最终都经过服务端必填校验。结果读取在对账后重新鉴权并读取当前坐标，避免并发修订导致错配。controller 不直接访问 Mapper。
