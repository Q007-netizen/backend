package com.filemate.server.support.attachment;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 附件解析专用的有界工作池和超时调度器。
 */
@Component
public class AttachmentParsingExecutors {

    private final ThreadPoolExecutor parsingExecutor;
    private final ScheduledExecutorService timeoutScheduler;

    public AttachmentParsingExecutors(
            @Value("${filemate.attachment.parser-core-size:2}") int coreSize,
            @Value("${filemate.attachment.parser-max-size:4}") int maxSize,
            @Value("${filemate.attachment.parser-queue-capacity:20}") int queueCapacity
    ) {
        if (coreSize <= 0 || maxSize < coreSize || queueCapacity <= 0) {
            throw new IllegalArgumentException(
                    "Attachment parser pool requires core > 0, max >= core and queue > 0");
        }

        parsingExecutor = new ThreadPoolExecutor(
                coreSize,
                maxSize,
                60,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                namedThreadFactory("attachment-parser-"),
                new ThreadPoolExecutor.AbortPolicy()
        );
        timeoutScheduler = Executors.newSingleThreadScheduledExecutor(
                namedThreadFactory("attachment-timeout-"));
    }

    public void execute(Runnable task) {
        parsingExecutor.execute(task);
    }

    public ScheduledFuture<?> schedule(Runnable task, Duration delay) {
        return timeoutScheduler.schedule(task, delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    public void shutdown() {
        // 超时调度器必须晚于解析池关闭，否则尚在队列中的解析任务启动时无法注册超时。
        parsingExecutor.shutdown();
        awaitThenForce(parsingExecutor);
        timeoutScheduler.shutdown();
        awaitThenForce(timeoutScheduler);
    }

    private static void awaitThenForce(java.util.concurrent.ExecutorService executor) {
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
