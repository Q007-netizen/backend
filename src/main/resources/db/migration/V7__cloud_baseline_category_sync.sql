ALTER TABLE fm_sync_baseline_session
    ADD COLUMN expected_category_count BIGINT UNSIGNED NOT NULL DEFAULT 0 AFTER expected_file_count,
    ADD COLUMN received_category_count BIGINT UNSIGNED NOT NULL DEFAULT 0 AFTER received_file_count,
    ADD COLUMN expected_relation_count BIGINT UNSIGNED NOT NULL DEFAULT 0 AFTER expected_category_count,
    ADD COLUMN received_relation_count BIGINT UNSIGNED NOT NULL DEFAULT 0 AFTER received_category_count,
    ADD COLUMN expected_category_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL AFTER expected_digest,
    ADD COLUMN expected_relation_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL AFTER expected_category_digest;

ALTER TABLE fm_sync_baseline_batch
    ADD COLUMN batch_type VARCHAR(16) NOT NULL DEFAULT 'FILES' AFTER batch_id,
    DROP INDEX uk_fm_baseline_batch_id,
    ADD UNIQUE KEY uk_fm_baseline_batch_id (session_id, batch_type, batch_id);
