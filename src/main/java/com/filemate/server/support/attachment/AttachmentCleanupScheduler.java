package com.filemate.server.support.attachment;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.po.FmAttachment;
import com.filemate.server.mapper.FmAttachmentMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 每日按主键游标分页重试到期附件的物理文件清理。
 */
@Component
public class AttachmentCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(AttachmentCleanupScheduler.class);

    private final FmAttachmentMapper attachmentMapper;
    private final AttachmentFileCleanupWorker cleanupWorker;
    private final int batchSize;
    private final AtomicBoolean running = new AtomicBoolean();

    public AttachmentCleanupScheduler(
            FmAttachmentMapper attachmentMapper,
            AttachmentFileCleanupWorker cleanupWorker,
            @Value("${filemate.attachment.cleanup-batch-size:100}") int batchSize
    ) {
        if (batchSize <= 0 || batchSize > 1_000) {
            throw new IllegalArgumentException(
                    "Attachment cleanup batch size must be between 1 and 1000");
        }
        this.attachmentMapper = attachmentMapper;
        this.cleanupWorker = cleanupWorker;
        this.batchSize = batchSize;
    }

    @Scheduled(
            cron = "${filemate.attachment.cleanup-cron:0 0 3 * * *}",
            zone = "${filemate.attachment.cleanup-zone:UTC}"
    )
    public void runDailyCleanup() {
        runCleanupCycle(Instant.now());
    }

    /**
     * 暴露单次清理周期，便于运维手动触发和集成测试验证，不开启长事务。
     */
    public CleanupReport runCleanupCycle(Instant cutoff) {
        if (!running.compareAndSet(false, true)) {
            return new CleanupReport(0, 0, 0, true);
        }

        int scanned = 0;
        int cleaned = 0;
        int failed = 0;
        long cursor = 0;
        try {
            while (true) {
                List<FmAttachment> page = findPendingPage(cutoff, cursor);
                if (page.isEmpty()) {
                    break;
                }

                for (FmAttachment attachment : page) {
                    cursor = attachment.getId();
                    scanned++;
                    if (cleanupWorker.cleanup(attachment.getId())) {
                        cleaned++;
                    } else {
                        failed++;
                    }
                }
                if (page.size() < batchSize) {
                    break;
                }
            }
        } finally {
            running.set(false);
        }

        log.info("Attachment cleanup cycle completed: scanned={}, cleaned={}, failed={}",
                scanned, cleaned, failed);
        return new CleanupReport(scanned, cleaned, failed, false);
    }

    private List<FmAttachment> findPendingPage(Instant cutoff, long cursor) {
        return attachmentMapper.selectList(
                new LambdaQueryWrapper<FmAttachment>()
                        .select(
                                FmAttachment::getId,
                                FmAttachment::getDeletedAt,
                                FmAttachment::getExpiresAt,
                                FmAttachment::getFileCleanedAt
                        )
                        .gt(FmAttachment::getId, cursor)
                        .isNull(FmAttachment::getFileCleanedAt)
                        .and(due -> due
                                .le(FmAttachment::getExpiresAt, cutoff)
                                .or(deleted -> deleted
                                        .isNotNull(FmAttachment::getDeletedAt)
                                        .isNull(FmAttachment::getExpiresAt)))
                        .orderByAsc(FmAttachment::getId)
                        .last("LIMIT " + batchSize)
        );
    }

    public record CleanupReport(int scanned, int cleaned, int failed, boolean skipped) {
    }
}
