# 操作审计：持久化

`AuditEventMapper.java` 是 `audit_event` 的 MyBatis-Plus Mapper，负责追加和按服务端范围条件分页查询。字段与 V10 迁移保持一致；跨模块写入只能经 `AuditApi`，其他模块不得直接访问此 Mapper。
