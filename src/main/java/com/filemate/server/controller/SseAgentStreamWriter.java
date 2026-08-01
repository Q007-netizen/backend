package com.filemate.server.controller;

import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.domain.vo.UsageVO;
import com.filemate.server.service.AgentStreamListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 将 Agent 领域流转换为 SSE，并管理该连接对应的心跳生命周期。
 */
final class SseAgentStreamWriter implements AgentStreamListener, AutoCloseable {

    static final long HEARTBEAT_INTERVAL_SECONDS = 15;

    private final SseEmitter emitter;
    private final ScheduledExecutorService heartbeatScheduler;
    private final AtomicBoolean connected = new AtomicBoolean(true);
    private final AtomicReference<ScheduledFuture<?>> heartbeatTask = new AtomicReference<>();

    private String assistantMessageId;

    SseAgentStreamWriter(
            SseEmitter emitter,
            ScheduledExecutorService heartbeatScheduler
    ) {
        this.emitter = emitter;
        this.heartbeatScheduler = heartbeatScheduler;
    }

    /**
     * 延迟15秒发送首个心跳，之后按相同间隔发送 SSE 注释行。
     */
    void startHeartbeat() {
        ScheduledFuture<?> scheduled = heartbeatScheduler.scheduleAtFixedRate(
                this::sendHeartbeat,
                HEARTBEAT_INTERVAL_SECONDS,
                HEARTBEAT_INTERVAL_SECONDS,
                TimeUnit.SECONDS
        );
        if (!heartbeatTask.compareAndSet(null, scheduled) || !connected.get()) {
            scheduled.cancel(false);
        }
    }

    void sendError(String code, String message) {
        if (!connected.get()) {
            return;
        }
        send(SseEmitter.event()
                .name("error")
                .data(Map.of("code", code, "message", message)));
        if (connected.get()) {
            emitter.complete();
        }
        close();
    }

    @Override
    public void onMessageCreated(String userMessageId, String assistantMessageId) {
        this.assistantMessageId = assistantMessageId;
        send(SseEmitter.event()
                .name("message.created")
                .data(Map.of(
                        "userMessageId", userMessageId,
                        "assistantMessageId", assistantMessageId
                )));
    }

    @Override
    public void onContentDelta(String delta) {
        send(SseEmitter.event()
                .name("content.delta")
                .data(Map.of("delta", delta)));
    }

    @Override
    public void onPlanCreated(AgentPlanVO plan) {
        send(SseEmitter.event().name("plan.created").data(plan));
    }

    @Override
    public void onUsage(UsageVO usage) {
        send(SseEmitter.event().name("usage").data(usage));
    }

    /**
     * 发送完成事件，携带 assistantMessageId 以便客户端在必要时进行后续处理。
     */
    @Override
    public void onDone() {
        if (!connected.get()) {
            return;
        }
        send(SseEmitter.event()
                .name("done")
                .data(assistantMessageId == null
                        ? Map.of()
                        : Map.of("assistantMessageId", assistantMessageId)));
        if (connected.get()) {
            emitter.complete();
        }
        close();
    }

    /**
     * 只发送注释而不是业务事件，客户端无需处理，但代理能感知连接仍然活跃。
     */
    private void sendHeartbeat() {
        send(SseEmitter.event().comment("ping"));
    }

    private void send(SseEmitter.SseEventBuilder event) {
        if (!connected.get()) {
            return;
        }
        try {
            emitter.send(event);
        } catch (Exception exception) {
            // 写出失败代表连接已经不可用；关闭心跳，但服务层模型流会继续完成。
            close();
        }
    }

    boolean isConnected() {
        return connected.get();
    }

    /**
     * 关闭心跳任务，标记连接已断开。
     */
    @Override
    public void close() {
        connected.set(false);
        ScheduledFuture<?> scheduled = heartbeatTask.getAndSet(null);
        if (scheduled != null) {
            scheduled.cancel(false);
        }
    }
}
