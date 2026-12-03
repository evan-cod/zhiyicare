# 幂等与服务间可靠交互：领域模型

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `IntegrationSubmission.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `IntegrationCallback.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `RequestIdempotency.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `IntegrationRepository.java` | 应用所需的读写端口，独立于 MyBatis/Spring HTTP |
