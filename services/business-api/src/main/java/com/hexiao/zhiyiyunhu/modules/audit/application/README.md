# 操作审计：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `AuditApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `AuditQueryService.java` | 读取和数据范围过滤 |
| `AuditAssembler.java` | 领域/查询视图与 DTO 转换 |

追加式脱敏审计；不记录健康报告原文、密码和令牌。
