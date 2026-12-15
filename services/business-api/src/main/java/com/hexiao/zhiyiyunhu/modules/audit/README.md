# 操作审计

追加式脱敏审计；不记录姓名、健康报告原文、执行备注、密码和令牌。

入口分层：controller → application → infrastructure；跨模块写入仅通过 `api/AuditApi`。

| 文件 | 职责 |
|---|---|
| `api/AuditApi.java` | 受控 action/objectType、封闭 Metadata；SUCCESS 写入强制加入现有业务事务 |
| `controller/AuditController.java` | `GET /api/v1/audit-events`，校验 `audit:read` 并接收契约查询参数 |
| `application/AuditService.java` | 服务端 actor/trace 追加、三角色范围并集、稳定分页、RFC3339 与脱敏响应 |
| `domain/AuditEvent.java` | `audit_event` 追加实体，包含可空 residentId，不联表获取业务正文 |
| `infrastructure/persistence/AuditEventMapper.java` | MyBatis-Plus 持久化与分页查询 |
| `dto/AuditDtos.java` | 字符串 ID、类型化 detail 的 HTTP 查询/响应结构 |

护理员范围通过 `ResidentAccessApi` 获取，不直接访问分配 Mapper。未登记对象和历史自由文本 detail 默认不返回。
