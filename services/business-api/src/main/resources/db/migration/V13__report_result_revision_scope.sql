-- 报告结果按 reportId + inputRevision + attempt + resultVersion 定位，防止不同修订互相覆盖。
-- 历史行只有在 outbox 能唯一确定修订时才回填；无法确认的修订保持 NULL，不猜测历史。

ALTER TABLE ai_report_result
    ADD COLUMN input_revision INT NULL COMMENT '不可变输入修订；新结果必填，无法确认的历史行保留 NULL' AFTER report_id;

UPDATE ai_report_result AS result
JOIN integration_submission AS submission
  ON submission.business_id = result.report_id
 AND submission.attempt = result.attempt
SET result.input_revision = submission.input_revision
WHERE (
    SELECT COUNT(*)
    FROM integration_submission AS candidates
    WHERE candidates.business_id = result.report_id
      AND candidates.attempt = result.attempt
) = 1;

ALTER TABLE ai_report_result
    DROP INDEX uk_result_version,
    ADD UNIQUE KEY uk_result_version (report_id, input_revision, attempt, result_version);
