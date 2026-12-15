-- 不可变文件版本摘要与报告抽取结果扩展。历史知识版本缺失摘要时保持 NULL，授权端点会明确拒绝。

ALTER TABLE knowledge_version
    ADD COLUMN file_sha256 CHAR(64) NULL COMMENT '创建版本时 file_object.sha256 的不可变快照' AFTER file_id;

ALTER TABLE ai_report_input_file
    ADD COLUMN file_sha256 CHAR(64) NULL COMMENT '输入版本绑定时文件摘要快照' AFTER file_id;

-- 只从仍存在的原始文件对象回填真实摘要；无法确认的旧记录继续保留 NULL。
UPDATE ai_report_input_file AS input_file
LEFT JOIN file_object AS fo ON fo.id = input_file.file_id
SET input_file.file_sha256 = fo.sha256
WHERE input_file.file_sha256 IS NULL;

ALTER TABLE ai_report_result
    ADD COLUMN warnings_json JSON NULL COMMENT '分析警告数组' AFTER needs_input,
    ADD COLUMN source_references_json JSON NULL COMMENT '抽取来源引用' AFTER warnings_json,
    ADD COLUMN model_metadata_json JSON NULL COMMENT '模型与解析元数据' AFTER source_references_json;
