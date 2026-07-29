package com.filemate.server.service;

import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmAgentPlanItem;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmMessageMapper;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentMessageReplayServiceTest {

    @Test
    void rebuildsAssistantPlanAndUsageFromPersistedMessages() {
        FmMessageMapper messageMapper = mock(FmMessageMapper.class);
        FmAgentPlanMapper planMapper = mock(FmAgentPlanMapper.class);
        FmAgentPlanItemMapper itemMapper = mock(FmAgentPlanItemMapper.class);
        ObjectMapper objectMapper = mock(ObjectMapper.class);
        AgentMessageReplayService service = new AgentMessageReplayService(
                messageMapper, planMapper, itemMapper, objectMapper);

        FmMessage user = message(10L, "user-public-id", "USER", "问题", "COMPLETED");
        user.setClientMessageId("client-id");
        user.setRequestFingerprint("fingerprint");
        FmMessage assistant = message(
                11L, "assistant-public-id", "ASSISTANT", "原回答", "COMPLETED");
        assistant.setReplyToMessageId(user.getId());
        assistant.setPromptTokens(12);
        assistant.setCompletionTokens(8);
        assistant.setTotalTokens(20);
        when(messageMapper.selectOne(any())).thenReturn(user, assistant);

        FmAgentPlan plan = new FmAgentPlan();
        plan.setId(21L);
        plan.setPublicId("plan-public-id");
        plan.setActionType("SEARCH");
        plan.setSummary("查找文件");
        plan.setRequiresConfirmation(false);
        plan.setExpiresAt(Instant.parse("2026-07-28T10:00:00Z"));
        when(planMapper.selectOne(any())).thenReturn(plan);
        FmAgentPlanItem item = new FmAgentPlanItem();
        item.setLocalFileId(101L);
        item.setItemIndex(0);
        when(itemMapper.selectList(any())).thenReturn(List.of(item));

        AgentMessageReplayService.ReplayResult result = service.find(1L, "client-id");

        assertNotNull(result);
        assertEquals("user-public-id", result.response().getUserMessageId());
        assertEquals("assistant-public-id", result.response().getAssistantMessage().getId());
        assertEquals("原回答", result.response().getAssistantMessage().getContent());
        assertEquals(20, result.response().getUsage().getTotalTokens());
        assertEquals("plan-public-id", result.response().getPlan().getPlanId());
        assertEquals(List.of(101L), result.response().getPlan().getAffectedFileIds());
    }

    private static FmMessage message(
            Long id,
            String publicId,
            String role,
            String content,
            String status
    ) {
        FmMessage message = new FmMessage();
        message.setId(id);
        message.setPublicId(publicId);
        message.setConversationId(1L);
        message.setRole(role);
        message.setContentType("MARKDOWN");
        message.setContent(content);
        message.setStatus(status);
        message.setCreatedAt(Instant.parse("2026-07-28T09:00:00Z"));
        return message;
    }
}
