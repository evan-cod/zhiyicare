-- V7 体检报告：不可变输入版本、执行状态与审核状态分离

CREATE TABLE ai_report (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    resident_id       BIGINT      NOT NULL,
    title             VARCHAR(128) NOT NULL,
    -- 当前输入版本；补充资料时递增，旧版本内容不再修改
    current_revision  INT         NOT NULL DEFAULT 1,
    -- AI 执行投影（由 Python 回调与对账维护）
    execution_status  VARCHAR(24) NOT NULL DEFAULT 'DRAFT'
        COMMENT 'DRAFT/SUBMITTING/QUEUED/RUNNING/SUCCEEDED/FAILED/NEEDS_INPUT/CANCELLED',
    -- 审核状态，独立于执行状态
    review_status     VARCHAR(24) NOT NULL DEFAULT 'NOT_READY'
        COMMENT 'NOT_READY/PENDING/NEEDS_MORE_INPUT/CONFIRMED/REJECTED',
    -- 当前尝试与作业；回调必须匹配这两个值才能改写结果
    current_attempt   INT         NOT NULL DEFAULT 0,
    current_job_id    VARCHAR(64) NULL,
    -- 结果版本：同一 attempt 内可能因重试产生新版本，回调按 resultVersion 单调递增
    current_result_version INT    NOT NULL DEFAULT 0,
    current_result_ref VARCHAR(64) NULL,
    summary           VARCHAR(2000) NULL,
    submitted_by      BIGINT      NULL,
    submitted_at      DATETIME(3) NULL,
    created_by        BIGINT      NOT NULL,
    created_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    version           INT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_report_resident (resident_id, created_at),
    KEY idx_report_exec (execution_status),
    KEY idx_report_review (review_status),
    CONSTRAINT fk_report_resident FOREIGN KEY (resident_id) REFERENCES resident (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 输入版本：提交后不可变；补充资料创建新的 revision 行
CREATE TABLE ai_report_input (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    report_id     BIGINT       NOT NULL,
    revision      INT          NOT NULL,
    manual_text   TEXT         NULL,
    metrics_json  JSON         NULL COMMENT '手工录入的指标数组，原始值不改写',
    status        VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SUBMITTED',
    submitted_at  DATETIME(3)  NULL,
    created_by    BIGINT       NOT NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_report_input_revision (report_id, revision),
    CONSTRAINT fk_report_input_report FOREIGN KEY (report_id) REFERENCES ai_report (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE ai_report_input_file (
    id          BIGINT NOT NULL AUTO_INCREMENT,
    input_id    BIGINT NOT NULL,
    file_id     BIGINT NOT NULL,
    sort_order  INT    NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_input_file (input_id, file_id),
    KEY idx_input_file_file (file_id),
    CONSTRAINT fk_input_file_input FOREIGN KEY (input_id) REFERENCES ai_report_input (id),
    CONSTRAINT fk_input_file_file FOREIGN KEY (file_id) REFERENCES file_object (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 审核记录：追加写，绑定 revision + attempt + resultVersion，避免审核错位
CREATE TABLE ai_report_review (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    report_id      BIGINT       NOT NULL,
    input_revision INT          NOT NULL,
    attempt        INT          NOT NULL,
    result_version INT          NOT NULL,
    decision       VARCHAR(24)  NOT NULL COMMENT 'CONFIRMED/REJECTED/NEEDS_MORE_INPUT',
    comment        VARCHAR(1000) NULL,
    reviewer_id    BIGINT       NOT NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_review_report (report_id, created_at),
    CONSTRAINT fk_review_report FOREIGN KEY (report_id) REFERENCES ai_report (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 提交记录（outbox）：与业务写入同事务，由调度器发送并重试
CREATE TABLE integration_submission (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    submission_type VARCHAR(32)  NOT NULL COMMENT 'REPORT_ANALYSIS',
    business_id     BIGINT       NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    input_revision  INT          NOT NULL,
    attempt         INT          NOT NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING/DELIVERING/DELIVERED/RETRY_WAIT/EXHAUSTED',
    attempt_count   INT          NOT NULL DEFAULT 0,
    next_retry_at   DATETIME(3)  NULL,
    last_error      VARCHAR(500) NULL,
    job_id          VARCHAR(64)  NULL,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_submission_idem (idempotency_key),
    KEY idx_submission_pending (status, next_retry_at),
    KEY idx_submission_business (submission_type, business_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 回调收件箱：eventId 唯一，重复或乱序事件在这里挡住
CREATE TABLE integration_callback (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    event_id    VARCHAR(64)  NOT NULL,
    business_id BIGINT       NOT NULL,
    job_id      VARCHAR(64)  NULL,
    attempt     INT          NOT NULL,
    revision    INT          NOT NULL,
    result_version INT       NOT NULL,
    payload_digest CHAR(64)  NOT NULL,
    outcome     VARCHAR(24)  NOT NULL COMMENT 'APPLIED/IGNORED_STALE/IGNORED_DUPLICATE/REJECTED',
    received_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_callback_event (event_id),
    KEY idx_callback_business (business_id, received_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 报告结果：每个 (attempt, resultVersion) 一行，完整分析保存在这里
CREATE TABLE ai_report_result (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    report_id      BIGINT      NOT NULL,
    attempt        INT         NOT NULL,
    result_version INT         NOT NULL,
    summary        TEXT        NULL,
    abnormal_items JSON        NULL,
    needs_input    JSON        NULL COMMENT 'AI 无法读取、需补充的输入项',
    result_digest  CHAR(64)    NOT NULL,
    created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_result_version (report_id, attempt, result_version),
    CONSTRAINT fk_result_report FOREIGN KEY (report_id) REFERENCES ai_report (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
