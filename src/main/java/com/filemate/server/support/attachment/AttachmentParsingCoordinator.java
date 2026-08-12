package com.filemate.server.support.attachment;

import com.filemate.server.support.attachment.event.AttachmentParseRequestedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 在上传事务提交后调度附件解析，并从真正开始解析时计算单文件超时。
 */
@Component
public class AttachmentParsingCoordinator {

    private static final Logger log = LoggerFactory.getLogger(AttachmentParsingCoordinator.class);

    private final AttachmentParsingExecutors executors;
    private final AttachmentParsingWorker worker;
    private final Duration timeout;

    public AttachmentParsingCoordinator(
            AttachmentParsingExecutors executors,
            AttachmentParsingWorker worker,
            @Value("${filemate.attachment.parser-timeout-seconds:60}") long timeoutSeconds
    ) {
        if (timeoutSeconds <= 0) {
            throw new IllegalArgumentException("Attachment parser timeout must be positive");
        }
        this.executors = executors;
        this.worker = worker;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onParseRequested(AttachmentParseRequestedEvent event) {
        try {
            executors.execute(() -> runWithTimeout(event.attachmentId()));
        } catch (RejectedExecutionException ex) {
            worker.markQueueFull(event.attachmentId());
            log.warn("Attachment parsing queue is full: attachmentId={}",
                    event.attachmentId());
        }
    }

    private void runWithTimeout(Long attachmentId) {
        if (!worker.beginParsing(attachmentId)) {
            return;
        }

        Thread parsingThread = Thread.currentThread();
        AtomicBoolean terminalSignalSent = new AtomicBoolean();
        ScheduledFuture<?> timeoutTask = executors.schedule(() -> {
            if (terminalSignalSent.compareAndSet(false, true)) {
                worker.markTimedOut(attachmentId);
                parsingThread.interrupt();
                log.warn("Attachment parsing timed out: attachmentId={}", attachmentId);
            }
        }, timeout);

        try {
            worker.parseStartedAttachment(attachmentId);
        } finally {
            if (terminalSignalSent.compareAndSet(false, true)) {
                timeoutTask.cancel(false);
            }
            // 线程池会复用工作线程，必须清除本次超时留下的中断标记。
            Thread.interrupted();
        }
    }
}
