package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.infrastructure.ai.DeepSeekClientFactory;
import com.filemate.server.service.IConversationService;
import com.filemate.server.support.agent.AgentChatAttachmentService;
import com.filemate.server.support.agent.CleanupDateRangeResolver;
import com.filemate.server.support.agent.CleanupCandidateService;
import com.filemate.server.support.agent.CleanupIntentValidator;
import com.filemate.server.support.agent.CleanupPlanProtectionService;
import com.filemate.server.support.agent.CleanupSuggestion;
import com.filemate.server.support.agent.CleanupReasonCode;
import com.filemate.server.support.agent.CleanupRiskLevel;
import com.filemate.server.support.agent.CleanupSuggestionRuleEngine;
import com.filemate.server.support.agent.OperationIntentParser;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class CleanupAgentTest {

    @Test
    void validStructuredIntentIsPersistedAsHumanAnswerNotRawJson() {
        CleanupAgent agent = configuredAgent("""
                {"action":"CLEANUP_SUGGESTION","dateFrom":null,"dateTo":null,
                 "timeBasis":"MODIFIED_AT","fileType":null,"directory":null,
                 "minimumSizeBytes":null,"limit":null}
                """);

        AgentChatResponseVO response = agent.process(
                "conversation", request("帮我查看最近两天的文件，有没有应该删除的"),
                10L, null, 20L, "ACCOUNT");

        assertEquals("ANSWER", response.getResponseType());
        assertEquals(com.filemate.server.enums.AgentTypeEnum.CLEANUP, response.getRoute());
        assertFalse(response.getAnswer().startsWith("{"));
        assertEquals("user-message", response.getUserMessageId());
        assertNotNull(response.getAssistantMessage());
    }

    @Test
    void unknownFileIdentityFallsBackToPersistedValidationMessage() {
        CleanupAgent agent = configuredAgent("""
                {"action":"CLEANUP_SUGGESTION","fileUid":"00000000-0000-4000-8000-000000000001"}
                """);

        AgentChatResponseVO response = agent.process(
                "conversation", request("分析最近的文件"),
                10L, null, 20L, "ACCOUNT");

        assertEquals("ANSWER", response.getResponseType());
        assertEquals("没有正确理解清理范围，请补充时间、文件类型或大小条件。",
                response.getAnswer());
        assertEquals("user-message", response.getUserMessageId());
    }

    @Test
    void suggestionsReturnFileListAndSearchResultReferencesWithoutPlan() {
        com.filemate.server.domain.po.FmCloudFileIndex file = new com.filemate.server.domain.po.FmCloudFileIndex();
        file.setFileUid("00000000-0000-4000-8000-000000000001");
        file.setLocalFileId(1L);
        file.setDisplayName("download.part");
        CleanupSuggestion suggestion = CleanupSuggestion.builder()
                .file(file)
                .reasonCode(CleanupReasonCode.TEMPORARY_FILE)
                .riskLevel(CleanupRiskLevel.LOW)
                .reason("临时或未完成下载文件，可检查是否仍需要")
                .build();
        CleanupAgent agent = configuredAgent("{\"action\":\"CLEANUP_SUGGESTION\"}",
                List.of(suggestion));

        AgentChatResponseVO response = agent.process(
                "conversation", request("分析最近的文件"),
                10L, null, 20L, "ACCOUNT");

        assertEquals("FILE_LIST", response.getResponseType());
        assertEquals(1, response.getFiles().size());
        assertEquals("download.part", response.getFiles().get(0).getDisplayName());
        assertNull(response.getPlan());
        assertTrue(response.getAnswer().contains("可检查是否仍需要"));
    }

    @Test
    void explicitLimitRestrictsTheFinalSuggestionList() {
        com.filemate.server.domain.po.FmCloudFileIndex first = cleanupFile(
                "00000000-0000-4000-8000-000000000001", 1L, "first.part");
        com.filemate.server.domain.po.FmCloudFileIndex second = cleanupFile(
                "00000000-0000-4000-8000-000000000002", 2L, "second.tmp");
        CleanupAgent agent = configuredAgent(
                "{\"action\":\"CLEANUP_SUGGESTION\",\"limit\":1}",
                List.of(suggestion(first), suggestion(second)));

        AgentChatResponseVO response = agent.process(
                "conversation", request("只给我一个清理建议"),
                10L, null, 20L, "ACCOUNT");

        assertEquals(1, response.getFiles().size());
        assertEquals("first.part", response.getFiles().get(0).getDisplayName());
        assertTrue(response.getAnswer().startsWith("我找到 1 个"));
    }

    private com.filemate.server.domain.po.FmCloudFileIndex cleanupFile(
            String fileUid, long localFileId, String displayName
    ) {
        com.filemate.server.domain.po.FmCloudFileIndex file =
                new com.filemate.server.domain.po.FmCloudFileIndex();
        file.setFileUid(fileUid);
        file.setLocalFileId(localFileId);
        file.setDisplayName(displayName);
        return file;
    }

    private CleanupSuggestion suggestion(
            com.filemate.server.domain.po.FmCloudFileIndex file
    ) {
        return CleanupSuggestion.builder()
                .file(file)
                .reasonCode(CleanupReasonCode.TEMPORARY_FILE)
                .riskLevel(CleanupRiskLevel.LOW)
                .reason("临时文件，可检查是否仍需要")
                .build();
    }

    private CleanupAgent configuredAgent(String modelJson) {
        return configuredAgent(modelJson, List.of());
    }

    private CleanupAgent configuredAgent(
            String modelJson, List<CleanupSuggestion> suggestions
    ) {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn(modelJson);
        DeepSeekClientFactory clientFactory = mock(DeepSeekClientFactory.class);
        when(clientFactory.create("ACCOUNT", null, AbstractAgent.DEEPSEEK_MODEL))
                .thenReturn(chatClient);
        AgentChatAttachmentService attachmentService = mock(AgentChatAttachmentService.class);
        when(attachmentService.resolve(anyString(), any(), anyLong(), anyString()))
                .thenReturn(List.of());
        CleanupCandidateService candidateService = mock(CleanupCandidateService.class);
        when(candidateService.findCandidates(any(), anyString(), anyLong(), anyString()))
                .thenReturn(List.of());
        CleanupPlanProtectionService planProtectionService = mock(CleanupPlanProtectionService.class);
        when(planProtectionService.findProtectedIdentities(anyLong(), anyLong(), anyString()))
                .thenReturn(java.util.Set.of());
        CleanupSuggestionRuleEngine ruleEngine = mock(CleanupSuggestionRuleEngine.class);
        when(ruleEngine.suggest(anyList(), anySet())).thenReturn(suggestions);

        AIProperties properties = mock(AIProperties.class);
        when(properties.getSystemMessage("cleanup")).thenReturn("structured cleanup prompt");
        MessageVO assistant = MessageVO.builder()
                .id("assistant-message")
                .role("ASSISTANT")
                .content("已识别清理范围，清理建议分析功能正在接入。")
                .build();
        CleanupAgent agent = spy(new CleanupAgent());
        ReflectionTestUtils.setField(agent, "aiProperties", properties);
        ReflectionTestUtils.setField(agent, "intentParser",
                new OperationIntentParser(new ObjectMapper()));
        ReflectionTestUtils.setField(agent, "intentValidator", new CleanupIntentValidator());
        ReflectionTestUtils.setField(agent, "dateRangeResolver", new CleanupDateRangeResolver());
        ReflectionTestUtils.setField(agent, "candidateService", candidateService);
        ReflectionTestUtils.setField(agent, "planProtectionService", planProtectionService);
        ReflectionTestUtils.setField(agent, "ruleEngine", ruleEngine);
        ReflectionTestUtils.setField(agent, "clientFactory", clientFactory);
        ReflectionTestUtils.setField(agent, "attachmentService", attachmentService);
        ReflectionTestUtils.setField(agent, "conversationService", mock(IConversationService.class));
        doReturn(new AbstractAgent.PersistedExchange("user-message", assistant))
                .when(agent).persistFinalExchange(
                        anyString(), any(AgentChatRequestDTO.class), anyString(), anyString(),
                        anyLong(), anyString(), anyLong(), anyList());
        return agent;
    }

    private AgentChatRequestDTO request(String question) {
        return AgentChatRequestDTO.builder()
                .question(question)
                .deviceId("11111111-1111-4111-8111-111111111111")
                .timezone("Asia/Shanghai")
                .clientNow("2026-08-11T10:00:00+08:00")
                .build();
    }
}
