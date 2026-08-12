package com.filemate.server.support.attachment;

import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.infrastructure.AttachmentStorage;
import com.filemate.server.mapper.FmAttachmentMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.InputStream;

/**
 * 在线程池中执行单个附件的读取、解析和结果保存。
 */
@Component
@RequiredArgsConstructor
public class AttachmentParsingWorker {

    private static final Logger log = LoggerFactory.getLogger(AttachmentParsingWorker.class);

    private final FmAttachmentMapper attachmentMapper;
    private final AttachmentStorage storage;
    private final AttachmentContentParser contentParser;
    private final AttachmentParsingPersistenceService persistenceService;

    public boolean beginParsing(Long attachmentId) {
        return persistenceService.markParsing(attachmentId);
    }

    public void parseStartedAttachment(Long attachmentId) {
        FmAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null || attachment.getDeletedAt() != null
                || !"PARSING".equals(attachment.getParseStatus())) {
            return;
        }

        long startedAt = System.nanoTime();
        try (InputStream input = storage.open(attachment.getStorageKey())) {
            byte[] content = input.readAllBytes();
            var result = contentParser.parse(
                    content,
                    attachment.getOriginalName(),
                    attachment.getDeclaredMimeType()
            );
            boolean saved = persistenceService.complete(attachmentId, result);
            if (saved) {
                log.info("Attachment parsing completed: attachmentId={}, status={}, elapsedMs={}",
                        attachment.getPublicId(),
                        result.status(),
                        elapsedMillis(startedAt));
            }
        } catch (Exception ex) {
            if (Thread.currentThread().isInterrupted()) {
                log.warn("Attachment parsing interrupted: attachmentId={}",
                        attachment.getPublicId());
                return;
            }
            persistenceService.markUnexpectedFailure(attachmentId);
            log.warn("Attachment parsing failed: attachmentId={}, elapsedMs={}",
                    attachment.getPublicId(), elapsedMillis(startedAt));
        }
    }

    public void markTimedOut(Long attachmentId) {
        persistenceService.markTimedOut(attachmentId);
    }

    public void markQueueFull(Long attachmentId) {
        persistenceService.markQueueFull(attachmentId);
    }

    private static long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }
}
