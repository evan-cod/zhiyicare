-- V2 老人档案与护理员分配

CREATE TABLE resident (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    resident_no     VARCHAR(32)  NOT NULL,
    name            VARCHAR(64)  NOT NULL,
    gender          VARCHAR(8)   NOT NULL,
    birth_date      DATE         NULL,
    id_card_enc     VARCHAR(255) NULL COMMENT '身份证密文，展示时脱敏',
    phone           VARCHAR(32)  NULL,
    contact_name    VARCHAR(64)  NULL,
    contact_phone   VARCHAR(32)  NULL,
    contact_relation VARCHAR(32) NULL,
    care_level      VARCHAR(16)  NULL COMMENT '护理等级，字典编码',
    health_notes    VARCHAR(1000) NULL,
    allergy_notes   VARCHAR(500) NULL,
    status          VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/LEFT/ARCHIVED',
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    version         INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_resident_no (resident_no),
    KEY idx_resident_status (status),
    KEY idx_resident_name (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE resident_assignment (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    resident_id  BIGINT      NOT NULL,
    caregiver_id BIGINT      NOT NULL,
    start_date   DATE        NOT NULL,
    end_date     DATE        NULL,
    status       VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/ENDED',
    created_by   BIGINT      NOT NULL,
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_assignment_resident (resident_id, status),
    KEY idx_assignment_caregiver (caregiver_id, status),
    CONSTRAINT fk_assignment_resident FOREIGN KEY (resident_id) REFERENCES resident (id),
    CONSTRAINT fk_assignment_caregiver FOREIGN KEY (caregiver_id) REFERENCES sys_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
