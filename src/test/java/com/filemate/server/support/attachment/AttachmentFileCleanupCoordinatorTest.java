package com.filemate.server.support.attachment;

import com.filemate.server.support.attachment.event.AttachmentFileCleanupRequestedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class AttachmentFileCleanupCoordinatorTest {

    private AttachmentCleanupExecutor executor;

    @AfterEach
    void shutdownExecutor() {
        if (executor != null) {
            executor.shutdown();
        }
    }

    @Test
    void cleanupSubmissionDoesNotWaitForPhysicalDeletion() throws Exception {
        AttachmentFileCleanupWorker worker = mock(AttachmentFileCleanupWorker.class);
        CountDownLatch cleanupStarted = new CountDownLatch(1);
        CountDownLatch allowCompletion = new CountDownLatch(1);
        doAnswer(invocation -> {
            cleanupStarted.countDown();
            allowCompletion.await(5, TimeUnit.SECONDS);
            return null;
        }).when(worker).cleanup(1L);

        executor = new AttachmentCleanupExecutor(10);
        AttachmentFileCleanupCoordinator coordinator =
                new AttachmentFileCleanupCoordinator(executor, worker);

        long startedAt = System.nanoTime();
        coordinator.onCleanupRequested(new AttachmentFileCleanupRequestedEvent(1L));
        long submissionMillis = (System.nanoTime() - startedAt) / 1_000_000;

        assertTrue(submissionMillis < 500, "删除接口不应等待磁盘文件清理完成");
        assertTrue(cleanupStarted.await(2, TimeUnit.SECONDS));
        allowCompletion.countDown();
        verify(worker, timeout(2_000)).cleanup(1L);
    }
}
