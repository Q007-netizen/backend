package com.filemate.server.support.attachment;

import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.infrastructure.AttachmentStorage;
import com.filemate.server.mapper.FmAttachmentMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * 根据已软删除的附件记录清理物理文件。
 */
@Component
@RequiredArgsConstructor
public class AttachmentFileCleanupWorker {

    private static final Logger log = LoggerFactory.getLogger(AttachmentFileCleanupWorker.class);

    private final FmAttachmentMapper attachmentMapper;
    private final AttachmentStorage storage;
    private final AttachmentFileCleanupPersistenceService persistenceService;

    public boolean cleanup(Long attachmentId) {
        FmAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null || attachment.getFileCleanedAt() != null) {
            return true;
        }

        Instant now = Instant.now();
        boolean dueByExpiry = attachment.getExpiresAt() != null
                && !attachment.getExpiresAt().isAfter(now);
        boolean deletedWithoutDelay = attachment.getDeletedAt() != null
                && attachment.getExpiresAt() == null;
        if (!dueByExpiry && !deletedWithoutDelay) {
            return true;
        }

        try {
            // deleteIfExists 语义使任务天然幂等，后续定时清理可以安全重试。
            storage.delete(attachment.getStorageKey());
            if (persistenceService.markFileCleaned(attachmentId, now)) {
                log.info("Attachment physical file cleaned: attachmentId={}",
                        attachment.getPublicId());
            }
            return true;
        } catch (Exception ex) {
            // 保留软删除记录供每日清理任务重试，不在日志中输出原始文件名或正文。
            log.warn("Attachment physical cleanup failed and will be retried: attachmentId={}",
                    attachment.getPublicId());
            return false;
        }
    }
}
