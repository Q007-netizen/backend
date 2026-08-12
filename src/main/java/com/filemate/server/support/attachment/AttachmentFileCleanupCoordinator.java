package com.filemate.server.support.attachment;

import com.filemate.server.support.attachment.event.AttachmentFileCleanupRequestedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.RejectedExecutionException;

/**
 * 仅在软删除事务提交成功后，把物理文件删除操作交给专用线程。
 */
@Component
public class AttachmentFileCleanupCoordinator {

    private static final Logger log =
            LoggerFactory.getLogger(AttachmentFileCleanupCoordinator.class);

    private final AttachmentCleanupExecutor executor;
    private final AttachmentFileCleanupWorker worker;

    public AttachmentFileCleanupCoordinator(AttachmentCleanupExecutor executor,
                                            AttachmentFileCleanupWorker worker) {
        this.executor = executor;
        this.worker = worker;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCleanupRequested(AttachmentFileCleanupRequestedEvent event) {
        try {
            executor.execute(() -> worker.cleanup(event.attachmentId()));
        } catch (RejectedExecutionException ex) {
            // 数据库仍保留 deleted_at，7.6 每日清理任务会重新发现并处理该文件。
            log.warn("Attachment cleanup queue is full; cleanup deferred: attachmentId={}",
                    event.attachmentId());
        }
    }
}
