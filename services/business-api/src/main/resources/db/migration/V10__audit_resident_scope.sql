-- V10 审计老人数据范围与稳定分页
-- resident_id 仅保存授权范围所需的标识，不复制老人姓名或业务正文。
ALTER TABLE audit_event
    ADD COLUMN resident_id BIGINT NULL AFTER object_id,
    DROP INDEX idx_audit_actor,
    ADD KEY idx_audit_actor_resident_created (actor_id, resident_id, created_at DESC, id DESC),
    ADD KEY idx_audit_created_id (created_at DESC, id DESC);
