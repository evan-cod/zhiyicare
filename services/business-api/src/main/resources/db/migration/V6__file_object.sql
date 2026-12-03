-- V6 私有文件对象
-- 只保存私有存储键与摘要，不保存可直接访问的路径；下载必须经业务授权接口。

CREATE TABLE file_object (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    storage_key     VARCHAR(255) NOT NULL COMMENT '私有卷内相对键，禁止出现 .. 或绝对路径',
    original_name   VARCHAR(255) NOT NULL,
    content_type    VARCHAR(128) NOT NULL,
    size_bytes      BIGINT       NOT NULL,
    sha256          CHAR(64)     NOT NULL,
    purpose         VARCHAR(32)  NOT NULL COMMENT 'REPORT_INPUT / KNOWLEDGE_SOURCE',
    owner_user_id   BIGINT       NOT NULL,
    business_type   VARCHAR(32)  NULL COMMENT 'REPORT / KNOWLEDGE',
    business_id     BIGINT       NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'STAGED' COMMENT 'STAGED / ATTACHED / ORPHANED',
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    attached_at     DATETIME(3)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_file_storage_key (storage_key),
    KEY idx_file_business (business_type, business_id),
    KEY idx_file_owner (owner_user_id, created_at),
    KEY idx_file_status (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
