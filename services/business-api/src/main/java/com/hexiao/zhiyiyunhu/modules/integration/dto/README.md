# 幂等与服务间可靠交互：协议对象

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `IntegrationRequests.java` | 输入字段、校验约束和并发 version；复杂模型实施时拆为独立文件 |
| `IntegrationResponses.java` | 输出字段、分页和脱敏视图；不返回内部存储路径 |
