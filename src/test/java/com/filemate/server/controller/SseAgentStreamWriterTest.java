package com.filemate.server.controller;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SseAgentStreamWriterTest {

    @Test
    void schedulesHeartbeatAndCancelsItWhenStreamCloses() throws Exception {
        SseEmitter emitter = mock(SseEmitter.class);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        ScheduledFuture<?> heartbeat = scheduledFuture();
        ArgumentCaptor<Runnable> heartbeatAction = ArgumentCaptor.forClass(Runnable.class);
        doReturn(heartbeat).when(scheduler).scheduleAtFixedRate(
                heartbeatAction.capture(),
                eq(15L),
                eq(15L),
                eq(TimeUnit.SECONDS)
        );
        SseAgentStreamWriter writer = new SseAgentStreamWriter(emitter, scheduler);

        writer.startHeartbeat();
        heartbeatAction.getValue().run();
        writer.close();

        verify(emitter).send(any(SseEmitter.SseEventBuilder.class));
        verify(heartbeat).cancel(false);
        assertFalse(writer.isConnected());
    }

    @Test
    void failedHeartbeatClosesConnectionAndCancelsSchedule() throws Exception {
        SseEmitter emitter = mock(SseEmitter.class);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        ScheduledFuture<?> heartbeat = scheduledFuture();
        ArgumentCaptor<Runnable> heartbeatAction = ArgumentCaptor.forClass(Runnable.class);
        doReturn(heartbeat).when(scheduler).scheduleAtFixedRate(
                heartbeatAction.capture(),
                eq(15L),
                eq(15L),
                eq(TimeUnit.SECONDS)
        );
        doThrow(new IOException("disconnected"))
                .when(emitter)
                .send(any(SseEmitter.SseEventBuilder.class));
        SseAgentStreamWriter writer = new SseAgentStreamWriter(emitter, scheduler);

        writer.startHeartbeat();
        heartbeatAction.getValue().run();

        verify(heartbeat).cancel(false);
        assertFalse(writer.isConnected());
    }

    @SuppressWarnings("unchecked")
    private static ScheduledFuture<?> scheduledFuture() {
        return mock(ScheduledFuture.class);
    }
}
