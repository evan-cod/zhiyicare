# 幂等与服务间可靠交互：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `IntegrationApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `IntegrationQueryService.java` | 读取和数据范围过滤 |
| `IntegrationAssembler.java` | 领域/查询视图与 DTO 转换 |

提供提交 outbox、回调 inbox、对账和重复请求登记；协调层注册业务处理器，避免循环依赖。
