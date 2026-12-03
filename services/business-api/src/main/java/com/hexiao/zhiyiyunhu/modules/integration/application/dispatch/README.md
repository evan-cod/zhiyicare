# 可靠交互调度

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `SubmissionDispatcher.java` | 扫描待提交记录并调用注册处理器 |
| `SubmissionHandler.java` | 业务模块实现的提交端口 |
| `CallbackRouter.java` | 签名校验后的幂等路由 |
| `CallbackHandler.java` | 业务模块注册的结果应用端口 |
| `ReconciliationScheduler.java` | 周期对账，复用同一结果应用逻辑 |
