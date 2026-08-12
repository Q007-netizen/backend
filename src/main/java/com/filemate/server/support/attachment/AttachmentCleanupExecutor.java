package com.filemate.server.support.attachment;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 物理附件清理专用的单线程有界队列，避免慢磁盘操作占用请求或解析线程。
 */
@Component
public class AttachmentCleanupExecutor {

    private final ThreadPoolExecutor executor;

    public AttachmentCleanupExecutor(
            @Value("${filemate.attachment.cleanup-queue-capacity:100}") int queueCapacity
    ) {
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException(
                    "Attachment cleanup queue capacity must be positive");
        }
        executor = new ThreadPoolExecutor(
                1,
                1,
                0,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                namedThreadFactory("attachment-cleanup-"),
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    public void execute(Runnable task) {
        executor.execute(task);
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static ThreadFactory namedThreadFactory(String prefix) {
        AtomicInteger sequence = new AtomicInteger();
        return task -> {
            Thread thread = new Thread(task, prefix + sequence.incrementAndGet());
            thread.setDaemon(false);
            return thread;
        };
    }
}
