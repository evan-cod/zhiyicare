# AI 会话授权与流代理：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `AiChatApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `AiChatQueryService.java` | 读取和数据范围过滤 |
| `AiChatAssembler.java` | 领域/查询视图与 DTO 转换 |

不在 MySQL 复制会话消息；Java 提供鉴权、只读工具和 SSE 代理，消息归 Mongo。
