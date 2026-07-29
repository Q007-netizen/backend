-- 首次云端索引基线的断点与批次幂等记录。
-- V4 只定义了最终索引表；本迁移补齐 start/files/complete 三阶段协议需要的状态。

SET NAMES utf8mb4;
SET time_zone = '+00:00';

CREATE TABLE IF NOT EXISTS fm_sync_baseline_session (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    device_id           BIGINT UNSIGNED NOT NULL,
    generation_id       CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expected_file_count BIGINT UNSIGNED NOT NULL,
    received_file_count BIGINT UNSIGNED NOT NULL DEFAULT 0,
    expected_digest     CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    status              VARCHAR(16) NOT NULL DEFAULT 'UPLOADING',
    started_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    completed_at        DATETIME(3) NULL,
    created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                        ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_baseline_session_generation (device_id, generation_id),
    CONSTRAINT fk_fm_baseline_session_device
        FOREIGN KEY (device_id) REFERENCES fm_client_device (id) ON DELETE CASCADE,
    CONSTRAINT chk_fm_baseline_session_status
        CHECK (status IN ('UPLOADING', 'COMPLETED', 'FAILED'))
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='文件索引基线上传会话';

CREATE TABLE IF NOT EXISTS fm_sync_baseline_batch (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    session_id      BIGINT UNSIGNED NOT NULL,
    batch_id        CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload_hash    CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    item_count      INT UNSIGNED NOT NULL,
    created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_fm_baseline_batch_id (session_id, batch_id),
    CONSTRAINT fk_fm_baseline_batch_session
        FOREIGN KEY (session_id) REFERENCES fm_sync_baseline_session (id) ON DELETE CASCADE
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='文件索引基线批次幂等记录';
