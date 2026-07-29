-- 为消息幂等重试保存请求指纹，并建立用户消息与 Assistant 回复的可靠关联。
ALTER TABLE fm_message
    ADD COLUMN request_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL
        COMMENT '规范化请求的 SHA-256，用于检测幂等键复用冲突'
        AFTER client_message_id,
    ADD COLUMN reply_to_message_id BIGINT UNSIGNED NULL
        COMMENT 'Assistant 回复对应的用户消息 ID'
        AFTER request_fingerprint,
    ADD UNIQUE KEY uk_fm_message_reply_to (reply_to_message_id),
    ADD CONSTRAINT fk_fm_message_reply_to
        FOREIGN KEY (reply_to_message_id) REFERENCES fm_message (id) ON DELETE SET NULL;
