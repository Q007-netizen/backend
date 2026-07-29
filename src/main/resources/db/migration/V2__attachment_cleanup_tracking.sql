-- 记录附件物理文件是否已经完成清理，避免每日任务重复访问同一存储键。
ALTER TABLE fm_attachment
    ADD COLUMN file_cleaned_at DATETIME(3) NULL
        COMMENT '原始物理文件清理完成时间，NULL 表示仍需清理'
        AFTER deleted_at,
    ADD KEY idx_fm_attachment_cleanup_pending
        (file_cleaned_at, expires_at, deleted_at, id);
