package com.filemate.server.controller;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.query.CursorPage;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.service.IAgentChatService;
import com.filemate.server.service.IMessageService;
import com.filemate.server.utils.RequestContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Conversation history and the current unified Agent chat endpoint. */
@RestController
@RequestMapping("/api/v1/conversations/{conversationId}/messages")
@RequiredArgsConstructor
public class MessageController {

    private final IMessageService messageService;
    private final IAgentChatService agentChatService;

    /**
     * 获取会话历史消息
     * */
    @GetMapping
    public ApiEnvelope<CursorPage<MessageVO>> list(
            @PathVariable String conversationId,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit,
            Authentication auth
    ) {
        var result = messageService.list(conversationId, cursor, Math.min(limit, 100),
                getPrincipalId(auth), getPrincipalType(auth));
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    /**
     * 聊天
     * */
    @PostMapping("/chat")
    public ApiEnvelope<AgentChatResponseVO> chat(
            @Valid @RequestBody AgentChatRequestDTO request,
            @PathVariable String conversationId,
            Authentication auth,
            @RequestHeader(value = "X-DeepSeek-Api-Key", required = false) String deepSeekApiKey
    ) {
        AgentChatResponseVO result = agentChatService.chat(
                request,
                conversationId,
                getPrincipalId(auth),
                getPrincipalType(auth),
                deepSeekApiKey
        );
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    private Long getPrincipalId(Authentication auth) {
        return Long.parseLong(auth.getName());
    }

    private String getPrincipalType(Authentication auth) {
        return (String) auth.getDetails();
    }
}
