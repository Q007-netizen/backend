package com.filemate.server.support.attachment;

import com.filemate.server.support.attachment.event.AttachmentParseRequestedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class AttachmentParsingCoordinatorTest {

    private AttachmentParsingExecutors executors;

    @AfterEach
    void shutdownExecutors() {
        if (executors != null) {
            executors.shutdown();
        }
    }

    @Test
    void submissionReturnsWithoutWaitingForParsing() throws Exception {
        AttachmentParsingWorker worker = mock(AttachmentParsingWorker.class);
        CountDownLatch parsingStarted = new CountDownLatch(1);
        CountDownLatch allowCompletion = new CountDownLatch(1);
        when(worker.beginParsing(1L)).thenReturn(true);
        doAnswer(invocation -> {
            parsingStarted.countDown();
            allowCompletion.await(5, TimeUnit.SECONDS);
            return null;
        }).when(worker).parseStartedAttachment(1L);

        executors = new AttachmentParsingExecutors(1, 1, 2);
        AttachmentParsingCoordinator coordinator =
                new AttachmentParsingCoordinator(executors, worker, 5);

        long startedAt = System.nanoTime();
        coordinator.onParseRequested(new AttachmentParseRequestedEvent(1L));
        long submissionMillis = (System.nanoTime() - startedAt) / 1_000_000;

        assertTrue(submissionMillis < 500, "提交解析任务不应等待文件解析完成");
        assertTrue(parsingStarted.await(2, TimeUnit.SECONDS));
        allowCompletion.countDown();
        verify(worker, timeout(2_000)).parseStartedAttachment(1L);
    }

    @Test
    void timeoutMarksFailureAndInterruptsParsingThread() throws Exception {
        AttachmentParsingWorker worker = mock(AttachmentParsingWorker.class);
        CountDownLatch interrupted = new CountDownLatch(1);
        when(worker.beginParsing(2L)).thenReturn(true);
        doAnswer(invocation -> {
            try {
                Thread.sleep(10_000);
            } catch (InterruptedException ex) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return null;
        }).when(worker).parseStartedAttachment(2L);

        executors = new AttachmentParsingExecutors(1, 1, 1);
        AttachmentParsingCoordinator coordinator =
                new AttachmentParsingCoordinator(executors, worker, 1);

        coordinator.onParseRequested(new AttachmentParseRequestedEvent(2L));

        assertTrue(interrupted.await(3, TimeUnit.SECONDS));
        verify(worker, timeout(2_000)).markTimedOut(2L);
    }

    @Test
    void fullQueueIsRejectedInsteadOfGrowingWithoutBound() throws Exception {
        AttachmentParsingWorker worker = mock(AttachmentParsingWorker.class);
        CountDownLatch firstTaskStarted = new CountDownLatch(1);
        CountDownLatch releaseFirstTask = new CountDownLatch(1);
        when(worker.beginParsing(anyLong())).thenReturn(true);
        doAnswer(invocation -> {
            if (invocation.getArgument(0, Long.class) == 10L) {
                firstTaskStarted.countDown();
                releaseFirstTask.await(5, TimeUnit.SECONDS);
            }
            return null;
        }).when(worker).parseStartedAttachment(anyLong());

        executors = new AttachmentParsingExecutors(1, 1, 1);
        AttachmentParsingCoordinator coordinator =
                new AttachmentParsingCoordinator(executors, worker, 5);

        coordinator.onParseRequested(new AttachmentParseRequestedEvent(10L));
        assertTrue(firstTaskStarted.await(2, TimeUnit.SECONDS));
        coordinator.onParseRequested(new AttachmentParseRequestedEvent(11L));
        coordinator.onParseRequested(new AttachmentParseRequestedEvent(12L));

        verify(worker, timeout(2_000)).markQueueFull(12L);
        releaseFirstTask.countDown();
    }
}
