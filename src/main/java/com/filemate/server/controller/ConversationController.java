package com.filemate.server.controller;

import com.filemate.server.domain.dto.CreateConversationDTO;
import com.filemate.server.domain.dto.UpdateConversationDTO;
import com.filemate.server.domain.query.CursorPage;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.domain.vo.ConversationVO;
import com.filemate.server.service.IConversationService;
import com.filemate.server.utils.RequestContext;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/conversations")
public class ConversationController {

    private final IConversationService conversationService;

    public ConversationController(IConversationService conversationService) {
        this.conversationService = conversationService;
    }

    /**
     * 创建对话。
     */
    @PostMapping
    public ApiEnvelope<ConversationVO> create(@RequestBody CreateConversationDTO request,
                                               Authentication auth) {//auth是登录用户信息，包含用户ID和用户类型
        var result = conversationService.create(request, getPrincipalId(auth), getPrincipalType(auth));
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    /**
     * 分页获取对话列表。
     */
    @GetMapping
    public ApiEnvelope<CursorPage<ConversationVO>> list(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit,
            Authentication auth) {
        var result = conversationService.list(cursor, Math.min(limit, 100),
                getPrincipalId(auth), getPrincipalType(auth));
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    /**
     * 获取对话详情。
     */
    @GetMapping("/{conversationId}")
    public ApiEnvelope<ConversationVO> get(@PathVariable String conversationId,
                                            Authentication auth) {
        var result = conversationService.get(conversationId,
                getPrincipalId(auth), getPrincipalType(auth));
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    /**
     * 修改对话标题或归档状态。
     */
    @PatchMapping("/{conversationId}")
    public ApiEnvelope<Void> update(@PathVariable String conversationId,
                                     @RequestBody UpdateConversationDTO request,
                                     Authentication auth) {
        conversationService.update(conversationId, request,
                getPrincipalId(auth), getPrincipalType(auth));
        return ApiEnvelope.success(RequestContext.getRequestId());
    }

    /**
     * 软删除对话。
     */
    @DeleteMapping("/{conversationId}")
    public ApiEnvelope<Void> delete(@PathVariable String conversationId,
                                     Authentication auth) {
        conversationService.delete(conversationId,
                getPrincipalId(auth), getPrincipalType(auth));
        return ApiEnvelope.success(RequestContext.getRequestId());
    }

    // ===== 内部方法 =====

    private Long getPrincipalId(Authentication auth) {
        return Long.parseLong(auth.getName());
    }

    private String getPrincipalType(Authentication auth) {
        return (String) auth.getDetails();
    }
}
