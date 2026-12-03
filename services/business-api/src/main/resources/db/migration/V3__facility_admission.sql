-- V3 楼栋、楼层、房间、床位与入住

CREATE TABLE building (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    name       VARCHAR(64) NOT NULL,
    code       VARCHAR(32) NOT NULL,
    sort_order INT         NOT NULL DEFAULT 0,
    status     VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_building_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE floor (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    building_id BIGINT      NOT NULL,
    name        VARCHAR(64) NOT NULL,
    floor_no    INT         NOT NULL,
    status      VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_floor_building_no (building_id, floor_no),
    CONSTRAINT fk_floor_building FOREIGN KEY (building_id) REFERENCES building (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE room (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    floor_id   BIGINT      NOT NULL,
    name       VARCHAR(64) NOT NULL,
    room_no    VARCHAR(32) NOT NULL,
    room_type  VARCHAR(16) NOT NULL DEFAULT 'SINGLE' COMMENT 'SINGLE/DOUBLE/MULTI',
    status     VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_room_floor_no (floor_id, room_no),
    CONSTRAINT fk_room_floor FOREIGN KEY (floor_id) REFERENCES floor (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE bed (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    room_id    BIGINT      NOT NULL,
    bed_no     VARCHAR(32) NOT NULL,
    status     VARCHAR(16) NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_bed_room_no (room_id, bed_no),
    CONSTRAINT fk_bed_room FOREIGN KEY (room_id) REFERENCES room (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE admission_record (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    resident_id  BIGINT      NOT NULL,
    admit_at     DATETIME(3) NOT NULL,
    discharge_at DATETIME(3) NULL,
    status       VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISCHARGED',
    note         VARCHAR(500) NULL,
    operated_by  BIGINT      NOT NULL,
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_admission_resident (resident_id, status),
    CONSTRAINT fk_admission_resident FOREIGN KEY (resident_id) REFERENCES resident (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 当前在住关系：resident 与 bed 均唯一，数据库层防止双占床与同一老人双入住
CREATE TABLE active_residency (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    resident_id  BIGINT      NOT NULL,
    bed_id       BIGINT      NOT NULL,
    admission_id BIGINT      NOT NULL,
    since        DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_active_resident (resident_id),
    UNIQUE KEY uk_active_bed (bed_id),
    UNIQUE KEY uk_active_admission (admission_id),
    CONSTRAINT fk_active_resident FOREIGN KEY (resident_id) REFERENCES resident (id),
    CONSTRAINT fk_active_bed FOREIGN KEY (bed_id) REFERENCES bed (id),
    CONSTRAINT fk_active_admission FOREIGN KEY (admission_id) REFERENCES admission_record (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE bed_transfer_record (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    admission_id     BIGINT      NOT NULL,
    from_bed_id      BIGINT      NOT NULL,
    to_bed_id        BIGINT      NOT NULL,
    transfer_at      DATETIME(3) NOT NULL,
    reason           VARCHAR(255) NULL,
    operated_by      BIGINT      NOT NULL,
    PRIMARY KEY (id),
    KEY idx_transfer_admission (admission_id),
    CONSTRAINT fk_transfer_admission FOREIGN KEY (admission_id) REFERENCES admission_record (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
