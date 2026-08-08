package com.filemate.server.controller;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.SendMessageDTO;
import com.filemate.server.domain.query.CursorPage;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.AgentResponseVO;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.service.IAgentChatService;
import com.filemate.server.service.IAgentMessageService;
import com.filemate.server.service.IMessageService;
import com.filemate.server.utils.RequestContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;

/**
 * 对话消息控制器。
 */
@RestController
@RequestMapping("/api/v1/conversations/{conversationId}/messages")
@RequiredArgsConstructor
public class MessageController {

    private final IMessageService messageService;
    private final IAgentMessageService agentMessageService;
    private final Executor agentTaskExecutor;
    private final ScheduledExecutorService agentHeartbeatScheduler;
    private final IAgentChatService agentChatService;
//构造器注入
//    public MessageController(
//            IMessageService messageService,
//            IAgentMessageService agentMessageService,
//            @Qualifier("agentTaskExecutor") Executor agentTaskExecutor,
//            @Qualifier("agentHeartbeatScheduler")
//            ScheduledExecutorService agentHeartbeatScheduler
//    ) {
//        this.messageService = messageService;
//        this.agentMessageService = agentMessageService;
//        this.agentTaskExecutor = agentTaskExecutor;
//        this.agentHeartbeatScheduler = agentHeartbeatScheduler;
//    }

    /**
     * 分页获取消息列表。
     */
    @GetMapping
    public ApiEnvelope<CursorPage<MessageVO>> list(
            @PathVariable String conversationId,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit,
            Authentication auth) {
        var result = messageService.list(conversationId, cursor, Math.min(limit, 100),
                getPrincipalId(auth), getPrincipalType(auth));
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    /**
     * 非流式发送 Agent 消息。
     */
    @PostMapping
    public ApiEnvelope<AgentResponseVO> send(
            @PathVariable String conversationId,// 对话 ID
            @Valid @RequestBody SendMessageDTO request,
            @RequestHeader(value = "X-DeepSeek-Api-Key", required = false) String deepSeekApiKey,
            Authentication auth
    ) {
        AgentResponseVO result = agentMessageService.send(
                conversationId,
                request,
                deepSeekApiKey,
                getPrincipalId(auth),
                getPrincipalType(auth)
        );
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    /**
     * SSE 事件流。模型 Token 到达时立即发送 content.delta，完成后再发送计划和用量。
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(
            @PathVariable String conversationId,
            @Valid @RequestBody SendMessageDTO request,
            @RequestHeader(value = "X-DeepSeek-Api-Key", required = false) String deepSeekApiKey,
            Authentication auth
    ) {
        Long principalId = getPrincipalId(auth);
        String principalType = getPrincipalType(auth);
        SseEmitter emitter = new SseEmitter(120_000L);
        SseAgentStreamWriter writer =
                new SseAgentStreamWriter(emitter, agentHeartbeatScheduler);
        emitter.onCompletion(writer::close);
        emitter.onTimeout(writer::close);
        emitter.onError(error -> writer.close());
        writer.startHeartbeat();

        try {
            agentTaskExecutor.execute(() -> {
                try {
                    agentMessageService.stream(
                            conversationId,
                            request,
                            deepSeekApiKey,
                            principalId,
                            principalType,
                            writer
                    );
                } catch (BusinessException ex) {
                    writer.sendError(ex.getErrorCode().name(), ex.getMessage());
                } catch (Exception ex) {
                    writer.sendError("INTERNAL_ERROR", "Agent 请求处理失败");
                }
            });
        } catch (RuntimeException rejected) {
            // 执行器拒绝任务时立即结束 SSE，不能留下只发送心跳的空连接。
            writer.sendError(
                    ApiErrorCode.RATE_LIMITED.name(),
                    "Agent 请求队列已满，请稍后重试"
            );
        }
        return emitter;
    }

    /**
     * 聊天(测试)
     */
    @PostMapping("/chat")
    public ApiEnvelope<AgentChatResponseVO> chat(
            @Valid @RequestBody AgentChatRequestDTO request,
            @PathVariable String conversationId, // 对话 UUID
            Authentication auth,
            @RequestHeader(value = "X-DeepSeek-Api-Key", required = false) String deepSeekApiKey) {
        AgentChatResponseVO result = agentChatService.chat(
                request,
                conversationId,
                getPrincipalId(auth),
                getPrincipalType(auth),
                deepSeekApiKey
        );
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }
    // ===== 内部方法 =====

    private Long getPrincipalId(Authentication auth) {
        return Long.parseLong(auth.getName());
    }

    private String getPrincipalType(Authentication auth) {
        return (String) auth.getDetails();
    }
}
