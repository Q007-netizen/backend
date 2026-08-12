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
import com.filemate.server.support.agent.FileSearchIntentValidator;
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
// 【新增 2026-08-06】序号引用（targetItemIndex）端到端测试
// 场景：Find 返回 3 个文件后，用户说"把第三个改名为 vacation.jpg"，
// RenameAgent 应从上一轮文件列表解析出第 3 个 UID 并走可信二次解析。
// ════════════════════════════════════════════════════════════════════
class RenameAgentOrdinalReferenceTest {

    private static final String UID1 = "11111111-1111-4111-8111-111111111111";
    private static final String UID2 = "22222222-2222-4222-8222-222222222222";
    private static final String UID3 = "33333333-3333-4333-8333-333333333333";

    @Test
    void ordinalReferenceResolvesThirdFileFromPreviousList() {
        String modelJson = """
                {"action":"RENAME","scope":"SINGLE","keywords":[],"dateFrom":null,"dateTo":null,
                 "fileType":null,"directory":null,"sizeMin":null,"sizeMax":null,
                 "sortField":null,"sortDirection":null,"limit":null,
                 "targetItemIndex":3,"newName":"vacation.jpg"}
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
                new ConversationFileListContext.FileRefEntry(0, UID1, "image-1.jpg", 1L),
                new ConversationFileListContext.FileRefEntry(1, UID2, "image-2.jpg", 2L),
                new ConversationFileListContext.FileRefEntry(2, UID3, "image-3.jpg", 3L)
        ));

        FmCloudFileIndex third = file(3L, UID3, "image-3.jpg");
        OperationTargetResolver targetResolver = mock(OperationTargetResolver.class);
        when(targetResolver.resolveSelected(List.of(UID3), 10L)).thenReturn(List.of(third));

        AIProperties properties = mock(AIProperties.class);
        when(properties.getSystemMessage("rename")).thenReturn("rename prompt");

        MessageVO assistant = MessageVO.builder()
                .id("assistant-msg").role("ASSISTANT").content("已找到目标文件").build();
        AgentPlanVO plan = AgentPlanVO.builder()
                .planId("99999999-9999-4999-8999-999999999999")
                .action("RENAME")
                .summary("重命名")
                .affectedFileIds(List.of(3L))
                .parameters(Map.of("newName", "vacation.jpg"))
                .requiresConfirmation(true)
                .build();

        RenameAgent agent = spy(new RenameAgent());
        ReflectionTestUtils.setField(agent, "aiProperties", properties);
        ReflectionTestUtils.setField(agent, "intentParser",
                new OperationIntentParser(new ObjectMapper()));
        ReflectionTestUtils.setField(agent, "searchIntentValidator",
                new FileSearchIntentValidator());
        ReflectionTestUtils.setField(agent, "planOutputValidator",
                new AgentPlanOutputValidator());
        ReflectionTestUtils.setField(agent, "fileListContext", fileListContext);
        ReflectionTestUtils.setField(agent, "targetResolver", targetResolver);
        ReflectionTestUtils.setField(agent, "clientFactory", clientFactory);
        ReflectionTestUtils.setField(agent, "attachmentService", attachmentService);
        ReflectionTestUtils.setField(agent, "conversationService",
                mock(IConversationService.class));
        doReturn(new OperationPlanPersistenceService.PersistedOperationPlan(
                "user-msg", assistant, plan))
                .when(agent).persistFinalPlanExchange(
                        anyString(), any(AgentChatRequestDTO.class), anyString(),
                        anyLong(), anyString(), anyLong(), anyList(),
                        any(AgentPlanOutputValidator.ValidatedAgentPlan.class));

        AgentChatResponseVO response = agent.process(
                "conversation",
                AgentChatRequestDTO.builder()
                        .question("把第三个改名为 vacation.jpg")
                        .deviceId("44444444-4444-4444-8444-444444444444")
                        .build(),
                10L,
                null,
                20L,
                "ACCOUNT"
        );

        assertEquals("CONFIRMATION_REQUIRED", response.getResponseType());
        assertEquals(AgentTypeEnum.RENAME, response.getRoute());
        // 关键：模型只输出了序号，服务端必须解析到第 3 个文件的 UID
        verify(targetResolver).resolveSelected(List.of(UID3), 10L);
        assertEquals("vacation.jpg", response.getPlan().getParameters().get("newName"));
    }

    @Test
    void outOfRangeOrdinalReturnsCleanFallback() {
        String modelJson = """
                {"action":"RENAME","scope":"SINGLE","keywords":[],"dateFrom":null,"dateTo":null,
                 "fileType":null,"directory":null,"sizeMin":null,"sizeMax":null,
                 "sortField":null,"sortDirection":null,"limit":null,
                 "targetItemIndex":4,"newName":"x.jpg"}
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
                new ConversationFileListContext.FileRefEntry(0, UID1, "image-1.jpg", 1L),
                new ConversationFileListContext.FileRefEntry(1, UID2, "image-2.jpg", 2L),
                new ConversationFileListContext.FileRefEntry(2, UID3, "image-3.jpg", 3L)
        ));

        AIProperties properties = mock(AIProperties.class);
        when(properties.getSystemMessage("rename")).thenReturn("rename prompt");
        MessageVO assistant = MessageVO.builder()
                .id("assistant-msg").role("ASSISTANT").content("回退").build();

        RenameAgent agent = spy(new RenameAgent());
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
                        .question("把第四个改名为 x.jpg")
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
