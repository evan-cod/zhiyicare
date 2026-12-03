-- V4 护理项目、护理计划、任务与执行记录

CREATE TABLE care_item (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    code        VARCHAR(32)  NOT NULL,
    name        VARCHAR(64)  NOT NULL,
    description VARCHAR(500) NULL,
    status      VARCHAR(16)  NOT NULL DEFAULT 'ENABLED',
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_care_item_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE care_plan (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    resident_id  BIGINT      NOT NULL,
    version_no   INT         NOT NULL DEFAULT 1,
    status       VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ACTIVE/ARCHIVED',
    start_date   DATE        NOT NULL,
    end_date     DATE        NULL,
    note         VARCHAR(500) NULL,
    created_by   BIGINT      NOT NULL,
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    version      INT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_care_plan_resident_status (resident_id, status),
    CONSTRAINT fk_care_plan_resident FOREIGN KEY (resident_id) REFERENCES resident (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE care_plan_item (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    plan_id     BIGINT       NOT NULL,
    care_item_id BIGINT      NOT NULL,
    frequency   VARCHAR(64)  NOT NULL COMMENT '如：每日两次、隔日一次',
    time_slots  VARCHAR(255) NOT NULL COMMENT '如：08:00,14:00,20:00',
    start_date  DATE         NOT NULL,
    end_date    DATE         NULL,
    assignee_id BIGINT       NULL,
    note        VARCHAR(255) NULL,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_plan_item_plan (plan_id),
    CONSTRAINT fk_plan_item_plan FOREIGN KEY (plan_id) REFERENCES care_plan (id),
    CONSTRAINT fk_plan_item_item FOREIGN KEY (care_item_id) REFERENCES care_item (id),
    CONSTRAINT fk_plan_item_assignee FOREIGN KEY (assignee_id) REFERENCES sys_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- dedup_key 唯一：同一老人、同一项目、同一执行窗口只能有一条任务
CREATE TABLE care_task (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    resident_id  BIGINT      NOT NULL,
    care_item_id BIGINT      NOT NULL,
    plan_id      BIGINT      NOT NULL,
    plan_item_id BIGINT      NOT NULL,
    window_start DATETIME(3) NOT NULL,
    window_end   DATETIME(3) NOT NULL,
    assignee_id  BIGINT      NULL,
    status       VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/IN_PROGRESS/COMPLETED/CANCELLED',
    dedup_key    CHAR(64)    NOT NULL,
    created_by   BIGINT      NOT NULL,
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    version      INT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_care_task_dedup (dedup_key),
    KEY idx_care_task_resident (resident_id, window_start),
    KEY idx_care_task_assignee (assignee_id, status),
    KEY idx_care_task_status (status, window_start),
    CONSTRAINT fk_care_task_resident FOREIGN KEY (resident_id) REFERENCES resident (id),
    CONSTRAINT fk_care_task_item FOREIGN KEY (care_item_id) REFERENCES care_item (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE care_task_record (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    task_id       BIGINT       NOT NULL,
    action        VARCHAR(16)  NOT NULL COMMENT 'START/COMPLETE/CORRECTION',
    operator_id   BIGINT       NOT NULL,
    result        VARCHAR(32)  NULL COMMENT 'NORMAL/ABNORMAL/NEEDS_FOLLOW_UP',
    note          VARCHAR(500) NULL,
    occurred_at   DATETIME(3)  NOT NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_task_record_task (task_id),
    CONSTRAINT fk_task_record_task FOREIGN KEY (task_id) REFERENCES care_task (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
