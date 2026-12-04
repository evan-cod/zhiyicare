-- 保留旧接口手动发布行为，新上传和在线编辑按版本启用自动发布。
ALTER TABLE knowledge_version
    ADD COLUMN auto_publish BOOLEAN NOT NULL DEFAULT FALSE;
