-- V8 知识库、会话与内部服务凭据

CREATE TABLE knowledge_document (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    title         VARCHAR(200) NOT NULL,
    description   VARCHAR(500) NULL,
    category      VARCHAR(32)  NOT NULL DEFAULT 'SOP' COMMENT 'SOP/REGULATION/TRAINING',
    -- 当前已发布版本；NULL 表示从没有任何版本上线，检索时不可见
    active_version_id BIGINT   NULL,
    status        VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/UNPUBLISHED',
    created_by    BIGINT       NOT NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    version       INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_kdoc_status (status),
    UNIQUE KEY uk_kdoc_title_versionless (title)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE knowledge_version (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    document_id    BIGINT       NOT NULL,
    version_no     INT          NOT NULL,
    file_id        BIGINT       NULL,
    source_text    MEDIUMTEXT   NULL COMMENT '纯文本源；与 file_id 二选一',
    ingest_status  VARCHAR(16)  NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING/RUNNING/READY/FAILED',
    publish_status VARCHAR(16)  NOT NULL DEFAULT 'UNPUBLISHED'
        COMMENT 'UNPUBLISHED/PUBLISHED/RETIRED',
    chunk_count    INT          NOT NULL DEFAULT 0,
    embedding_model VARCHAR(64) NULL,
    embedding_profile VARCHAR(64) NULL COMMENT '模型+维度，变更时需重建索引',
    error_message  VARCHAR(500) NULL,
    created_by     BIGINT       NOT NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    ready_at       DATETIME(3)  NULL,
    published_at   DATETIME(3)  NULL,
    retired_at     DATETIME(3)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_kver_doc_no (document_id, version_no),
    KEY idx_kver_ingest (ingest_status),
    KEY idx_kver_publish (publish_status),
    CONSTRAINT fk_kver_document FOREIGN KEY (document_id) REFERENCES knowledge_document (id),
    CONSTRAINT fk_kver_file FOREIGN KEY (file_id) REFERENCES file_object (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

ALTER TABLE knowledge_document
    ADD CONSTRAINT fk_kdoc_active_version FOREIGN KEY (active_version_id) REFERENCES knowledge_version (id);

-- 会话：归属与软删除。消息内容存 Mongo，这里只保留业务索引与状态
CREATE TABLE chat_conversation (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    owner_id    BIGINT       NOT NULL,
    title       VARCHAR(200) NOT NULL,
    status      VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DELETED',
    message_count INT        NOT NULL DEFAULT 0,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_chat_conv_owner (owner_id, updated_at),
    CONSTRAINT fk_chat_conv_owner FOREIGN KEY (owner_id) REFERENCES sys_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- AI 作业（报告分析 / 知识导入）在 Java 侧的投影与请求映射
CREATE TABLE ai_operation (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    operation_type VARCHAR(32)  NOT NULL COMMENT 'REPORT_ANALYSIS/KNOWLEDGE_INGEST',
    business_id    BIGINT       NOT NULL,
    job_id         VARCHAR(64)  NULL,
    input_revision INT          NOT NULL DEFAULT 1,
    attempt        INT          NOT NULL DEFAULT 1,
    status         VARCHAR(24)  NOT NULL DEFAULT 'QUEUED'
        COMMENT 'QUEUED/RUNNING/SUCCEEDED/FAILED/NEEDS_INPUT/CANCELLED',
    stage          VARCHAR(32)  NULL,
    progress       INT          NOT NULL DEFAULT 0,
    error_message  VARCHAR(500) NULL,
    last_polled_at DATETIME(3)  NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_op_job (job_id),
    KEY idx_ai_op_business (operation_type, business_id),
    KEY idx_ai_op_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
