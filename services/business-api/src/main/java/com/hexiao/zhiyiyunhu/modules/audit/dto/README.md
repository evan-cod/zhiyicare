# 操作审计：协议对象

`AuditDtos.java` 定义审计查询与响应视图：字符串 ID、可空 residentId、类型化 detail、traceId 和 RFC3339 时间。分页响应复用共享 `PageResult`，不暴露持久化实体、内部备注或任意历史自由文本。
