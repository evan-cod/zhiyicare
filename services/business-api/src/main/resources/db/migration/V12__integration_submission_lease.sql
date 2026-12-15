-- V12 报告 outbox 租约恢复：崩溃后的到期 DELIVERING 可被其他执行者领取。
-- 不新增唯一约束，避免既有重复业务数据导致迁移失败。

ALTER TABLE integration_submission
    ADD COLUMN lease_owner VARCHAR(96) NULL AFTER job_id,
    ADD COLUMN lease_expires_at DATETIME(3) NULL AFTER lease_owner,
    ADD COLUMN version INT NOT NULL DEFAULT 0 AFTER lease_expires_at,
    ADD KEY idx_submission_recovery (status, lease_expires_at, next_retry_at, id);
