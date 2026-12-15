# 操作审计：领域模型

`AuditEvent.java` 映射追加式 `audit_event` 行，包含 actor/action/objectType/objectId、可空 residentId、result、受控 detail、traceId 和 createdAt。审计只追加，不通过更新历史行伪造新操作，也不联表获取老人姓名或业务正文。
