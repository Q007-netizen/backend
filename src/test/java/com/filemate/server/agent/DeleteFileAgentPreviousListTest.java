package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.support.agent.AgentChatAttachmentService;
import com.filemate.server.support.agent.AgentPlanOutputValidator;
import com.filemate.server.support.agent.ConversationFileListContext;
import com.filemate.server.infrastructure.ai.DeepSeekClientFactory;
import com.filemate.server.service.IConversationService;
import com.filemate.server.support.agent.OperationIntentParser;
import com.filemate.server.support.agent.OperationPlanPersistenceService;
import com.filemate.server.support.agent.OperationTargetResolver;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// ════════════════════════════════════════════════════════════════════
// 【新增 2026-08-06】整批引用（targetFromPreviousList）端到端测试
// 场景：Find 返回 3 张图片后，用户说"把这些图片都删掉"，
// DeleteFileAgent 应从上一轮 SEARCH_RESULT 列表解析全部 UID 并生成
// 移入回收站计划，而不是重新全量搜索图片再让用户选择。
// ════════════════════════════════════════════════════════════════════
class DeleteFileAgentPreviousListTest {

    private static final String UID1 = "11111111-1111-4111-8111-111111111111";
    private static final String UID2 = "22222222-2222-4222-8222-222222222222";
    private static final String UID3 = "33333333-3333-4333-8333-333333333333";

    @Test
    void bulkPreviousListReferenceCreatesRecycleBinPlanWithoutResearch() {
        String modelJson = """
                {"action":"MOVE_TO_TRASH","scope":"ALL_MATCHES","keywords":[],"dateFrom":null,"dateTo":null,
                 "fileType":null,"directory":null,"sizeMin":null,"sizeMax":null,
                 "sortField":null,"sortDirection":null,"limit":null,
                 "targetItemIndex":null,"targetFromPreviousList":true}
                """;
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn(modelJson);
        DeepSeekClientFactory clientFactory = mock(DeepSeekClientFactory.class);
        when(clientFactory.create("ACCOUNT", null, AbstractAgent.DEEPSEEK_MODEL))
                .thenReturn(chatClient);
        AgentChatAttachmentService attachmentService = mock(AgentChatAttachmentService.class);
        when(attachmentService.resolve(anyString(), any(), anyLong(), anyString()))
                .thenReturn(List.of());

        ConversationFileListContext fileListContext = mock(ConversationFileListContext.class);
        when(fileListContext.loadRecentSearchResult("conversation", 10L)).thenReturn(List.of(
                new ConversationFileListContext.FileRefEntry(0, UID1, "img-1.jpg", 1L),
                new ConversationFileListContext.FileRefEntry(1, UID2, "img-2.jpg", 2L),
                new ConversationFileListContext.FileRefEntry(2, UID3, "img-3.jpg", 3L)
        ));

        FmCloudFileIndex f1 = file(1L, UID1, "img-1.jpg");
        FmCloudFileIndex f2 = file(2L, UID2, "img-2.jpg");
        FmCloudFileIndex f3 = file(3L, UID3, "img-3.jpg");
        OperationTargetResolver targetResolver = mock(OperationTargetResolver.class);
        when(targetResolver.resolveSelected(List.of(UID1, UID2, UID3), 10L))
                .thenReturn(List.of(f1, f2, f3));

        AIProperties properties = mock(AIProperties.class);
        when(properties.getSystemMessage("delete-file")).thenReturn("delete prompt");

        DeleteFileAgent agent = spy(new DeleteFileAgent());
        ReflectionTestUtils.setField(agent, "aiProperties", properties);
        ReflectionTestUtils.setField(agent, "intentParser",
                new OperationIntentParser(new ObjectMapper()));
        ReflectionTestUtils.setField(agent, "planOutputValidator",
                new AgentPlanOutputValidator());
        ReflectionTestUtils.setField(agent, "fileListContext", fileListContext);
        ReflectionTestUtils.setField(agent, "targetResolver", targetResolver);
        ReflectionTestUtils.setField(agent, "clientFactory", clientFactory);
        ReflectionTestUtils.setField(agent, "attachmentService", attachmentService);
        ReflectionTestUtils.setField(agent, "conversationService",
                mock(IConversationService.class));

        AgentPlanVO plan = AgentPlanVO.builder()
                .planId("99999999-9999-4999-8999-999999999999")
                .action("MOVE_TO_TRASH")
                .summary("将 3 个文件移入安全回收站")
                .affectedFileIds(List.of(1L, 2L, 3L))
                .parameters(Map.of())
                .requiresConfirmation(true)
                .build();
        doReturn(new OperationPlanPersistenceService.PersistedOperationPlan(
                "user-message", null, plan))
                .when(agent).persistFinalPlanExchange(
                        anyString(), any(AgentChatRequestDTO.class), anyString(),
                        anyLong(), anyString(), anyLong(), anyList(),
                        any(AgentPlanOutputValidator.ValidatedAgentPlan.class));

        AgentChatResponseVO response = agent.process(
                "conversation",
                AgentChatRequestDTO.builder()
                        .clientMessageId("55555555-5555-4555-8555-555555555555")
                        .question("把这些图片都删掉")
                        .deviceId("44444444-4444-4444-8444-444444444444")
                        .build(),
                10L,
                null,
                20L,
                "ACCOUNT"
        );

        assertEquals("CONFIRMATION_REQUIRED", response.getResponseType());
        assertEquals(AgentTypeEnum.DELETE_FILE, response.getRoute());
        // 关键：模型只输出整批标志，服务端必须解析上一轮列表的 3 个 UID
        verify(targetResolver).resolveSelected(List.of(UID1, UID2, UID3), 10L);
        assertEquals(List.of(1L, 2L, 3L), response.getPlan().getAffectedFileIds());
        assertEquals(3, response.getFiles().size());
    }

    @Test
    void bulkReferenceWithoutPreviousListReturnsCleanFallback() {
        String modelJson = """
                {"action":"MOVE_TO_TRASH","scope":"ALL_MATCHES","keywords":[],"dateFrom":null,"dateTo":null,
                 "fileType":null,"directory":null,"sizeMin":null,"sizeMax":null,
                 "sortField":null,"sortDirection":null,"limit":null,
                 "targetItemIndex":null,"targetFromPreviousList":true}
                """;
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn(modelJson);
        DeepSeekClientFactory clientFactory = mock(DeepSeekClientFactory.class);
        when(clientFactory.create("ACCOUNT", null, AbstractAgent.DEEPSEEK_MODEL))
                .thenReturn(chatClient);
        AgentChatAttachmentService attachmentService = mock(AgentChatAttachmentService.class);
        when(attachmentService.resolve(anyString(), any(), anyLong(), anyString()))
                .thenReturn(List.of());

        ConversationFileListContext fileListContext = mock(ConversationFileListContext.class);
        when(fileListContext.loadRecentSearchResult("conversation", 10L)).thenReturn(List.of());

        AIProperties properties = mock(AIProperties.class);
        when(properties.getSystemMessage("delete-file")).thenReturn("delete prompt");

        MessageVO assistant = MessageVO.builder()
                .id("assistant-msg").role("ASSISTANT").content("回退").build();

        DeleteFileAgent agent = spy(new DeleteFileAgent());
        ReflectionTestUtils.setField(agent, "aiProperties", properties);
        ReflectionTestUtils.setField(agent, "intentParser",
                new OperationIntentParser(new ObjectMapper()));
        ReflectionTestUtils.setField(agent, "fileListContext", fileListContext);
        ReflectionTestUtils.setField(agent, "clientFactory", clientFactory);
        ReflectionTestUtils.setField(agent, "attachmentService", attachmentService);
        ReflectionTestUtils.setField(agent, "conversationService",
                mock(IConversationService.class));
        doReturn(new AbstractAgent.PersistedExchange("user-msg", assistant))
                .when(agent).persistFinalExchange(
                        anyString(), any(AgentChatRequestDTO.class), anyString(), anyString(),
                        anyLong(), anyString(), anyLong(), anyList());

        AgentChatResponseVO response = agent.process(
                "conversation",
                AgentChatRequestDTO.builder()
                        .question("把这些图片都删掉")
                        .deviceId("44444444-4444-4444-8444-444444444444")
                        .build(),
                10L,
                null,
                20L,
                "ACCOUNT"
        );

        assertEquals("ANSWER", response.getResponseType());
        assertTrue(response.getAnswer().contains("上一步"));
    }

    private FmCloudFileIndex file(Long id, String uid, String name) {
        FmCloudFileIndex file = new FmCloudFileIndex();
        file.setId(id);
        file.setFileUid(uid);
        file.setLocalFileId(id);
        file.setDisplayName(name);
        return file;
    }
}
