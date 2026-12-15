# 操作审计：HTTP 边界

`AuditController.java` 实现 `GET /api/v1/audit-events`，通过 `PermissionChecker` 要求 `audit:read`，接收 action/objectType/objectId/result/residentId/actorId/from/to 和分页参数。controller 不操作 Mapper，不返回老人姓名、报告正文或内部存储信息。
