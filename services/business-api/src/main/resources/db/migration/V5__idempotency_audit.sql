-- V5 幂等记录与审计

CREATE TABLE request_idempotency (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    actor_id       BIGINT       NOT NULL,
    operation      VARCHAR(64)  NOT NULL,
    idem_key       VARCHAR(128) NOT NULL,
    request_hash   CHAR(64)     NOT NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'IN_PROGRESS' COMMENT 'IN_PROGRESS/COMPLETED/FAILED',
    response_body  TEXT         NULL,
    expires_at     DATETIME(3)  NOT NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_idem_scope (actor_id, operation, idem_key),
    KEY idx_idem_expiry (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE audit_event (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    actor_id    BIGINT       NULL,
    action      VARCHAR(64)  NOT NULL,
    object_type VARCHAR(32)  NOT NULL,
    object_id   VARCHAR(64)  NULL,
    result      VARCHAR(16)  NOT NULL COMMENT 'SUCCESS/DENIED/FAILED',
    detail      VARCHAR(1000) NULL COMMENT '脱敏摘要，不写完整敏感数据',
    trace_id    VARCHAR(64)  NULL,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_audit_actor (actor_id, created_at),
    KEY idx_audit_object (object_type, object_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
