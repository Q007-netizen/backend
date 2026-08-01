package com.filemate.server.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmAgentPlanItem;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.domain.vo.AgentResponseVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.domain.vo.UsageVO;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmMessageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 根据 clientMessageId 重建第一次请求的结果，不触发新的模型调用。
 */
@Service
@RequiredArgsConstructor
public class AgentMessageReplayService {

    private final FmMessageMapper messageMapper;
    private final FmAgentPlanMapper planMapper;
    private final FmAgentPlanItemMapper planItemMapper;
    private final ObjectMapper objectMapper;

    // 根据 conversationId 和 clientMessageId 查询历史消息对，重建第一次请求的结果。
    public ReplayResult find(Long conversationId, String clientMessageId) {
        FmMessage userMessage = messageMapper.selectOne(
                new LambdaQueryWrapper<FmMessage>()
                        .eq(FmMessage::getConversationId, conversationId)
                        .eq(FmMessage::getClientMessageId, clientMessageId)
                        .eq(FmMessage::getRole, "USER")
                        .isNull(FmMessage::getDeletedAt)
        );
        if (userMessage == null) {
            return null;
        }

        FmMessage assistantMessage = findAssistantMessage(conversationId, userMessage);
        if (assistantMessage == null) {
            // 唯一键已占用但首次请求尚未形成完整消息对，禁止再次调用模型。
            throw new BusinessException(
                    ApiErrorCode.DUPLICATE_CLIENT_MESSAGE,
                    "原消息请求仍在处理中"
            );
        }

        AgentPlanVO plan = findPlan(assistantMessage.getId());
        MessageVO assistant = MessageVO.builder()
                .id(assistantMessage.getPublicId())
                .role(assistantMessage.getRole())
                .content(assistantMessage.getContent())
                .contentType(assistantMessage.getContentType())
                .status(assistantMessage.getStatus())
                .attachments(Collections.emptyList())
                .plan(plan)
                .createdAt(assistantMessage.getCreatedAt() == null
                        ? null : assistantMessage.getCreatedAt().toString())
                .build();
        UsageVO usage = UsageVO.builder()
                .promptTokens(zeroIfNull(assistantMessage.getPromptTokens()))
                .completionTokens(zeroIfNull(assistantMessage.getCompletionTokens()))
                .totalTokens(zeroIfNull(assistantMessage.getTotalTokens()))
                .build();
        AgentResponseVO response = AgentResponseVO.builder()
                .userMessageId(userMessage.getPublicId())
                .assistantMessage(assistant)
                .plan(plan)
                .usage(usage)
                .build();
        return new ReplayResult(userMessage, response);
    }

    private FmMessage findAssistantMessage(Long conversationId, FmMessage userMessage) {
        FmMessage assistant = messageMapper.selectOne(
                new LambdaQueryWrapper<FmMessage>()
                        .eq(FmMessage::getConversationId, conversationId)
                        .eq(FmMessage::getReplyToMessageId, userMessage.getId())
                        .eq(FmMessage::getRole, "ASSISTANT")
                        .isNull(FmMessage::getDeletedAt)
        );
        if (assistant != null) {
            return assistant;
        }

        // 兼容 V3 迁移前已经存在、尚未保存 reply_to_message_id 的历史消息。
        return messageMapper.selectOne(
                new LambdaQueryWrapper<FmMessage>()
                        .eq(FmMessage::getConversationId, conversationId)
                        .eq(FmMessage::getRole, "ASSISTANT")
                        .gt(FmMessage::getId, userMessage.getId())
                        .isNull(FmMessage::getDeletedAt)
                        .orderByAsc(FmMessage::getId)
                        .last("LIMIT 1")
        );
    }

    private AgentPlanVO findPlan(Long assistantMessageId) {
        FmAgentPlan plan = planMapper.selectOne(
                new LambdaQueryWrapper<FmAgentPlan>()
                        .eq(FmAgentPlan::getAssistantMessageId, assistantMessageId)
        );
        if (plan == null) {
            return null;
        }
        List<Long> fileIds = planItemMapper.selectList(
                new LambdaQueryWrapper<FmAgentPlanItem>()
                        .eq(FmAgentPlanItem::getPlanId, plan.getId())
                        .orderByAsc(FmAgentPlanItem::getItemIndex)
        ).stream().map(FmAgentPlanItem::getLocalFileId).toList();
        return AgentPlanVO.builder()
                .planId(plan.getPublicId())
                .action(plan.getActionType())
                .summary(plan.getSummary())
                .reason(plan.getReason())
                .affectedFileIds(fileIds)
                .parameters(readParameters(plan.getParametersJson()))
                .requiresConfirmation(Boolean.TRUE.equals(plan.getRequiresConfirmation()))
                .expiresAt(plan.getExpiresAt() == null ? null : plan.getExpiresAt().toString())
                .build();
    }

    private Map<String, Object> readParameters(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception exception) {
            return Collections.emptyMap();
        }
    }

    private int zeroIfNull(Integer value) {
        return value == null ? 0 : value;
    }

    public record ReplayResult(FmMessage userMessage, AgentResponseVO response) {
    }
}
