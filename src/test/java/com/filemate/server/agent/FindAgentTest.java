package com.filemate.server.agent;

import com.filemate.server.config.AIProperties;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.FileSearchParams;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.enums.FileQuerySortDirection;
import com.filemate.server.enums.FileQuerySortField;
import com.filemate.server.support.agent.AgentChatAttachmentService;
import com.filemate.server.infrastructure.ai.DeepSeekClientFactory;
import com.filemate.server.support.agent.FileSearchIntentValidator;
import com.filemate.server.support.agent.FileSearchService;
import com.filemate.server.service.IConversationService;
import com.filemate.server.support.agent.OperationIntentParser;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FindAgentTest {

    @Test
    void recentThreeImagesReturnsPersistedOrderedFileListInsteadOfRawJson() {
        String modelJson = """
                {"action":"SEARCH","keywords":[],"dateFrom":null,"dateTo":null,
                 "fileType":"IMAGE","directory":null,"sizeMin":null,"sizeMax":null,
                 "sortField":"MODIFIED_AT","sortDirection":"DESC","limit":3}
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

        FileSearchService fileSearchService = mock(FileSearchService.class);
        List<FmCloudFileIndex> files = List.of(file(1), file(2), file(3));
        when(fileSearchService.searchForFind(any(FileSearchParams.class), eq(10L)))
                .thenReturn(files);

        AIProperties properties = mock(AIProperties.class);
        when(properties.getSystemMessage("find")).thenReturn("structured find prompt");
        MessageVO assistant = MessageVO.builder()
                .id("assistant-message")
                .role("ASSISTANT")
                .content("找到 3 个匹配文件")
                .build();
        FindAgent agent = spy(new FindAgent());
        ReflectionTestUtils.setField(agent, "aiProperties", properties);
        ReflectionTestUtils.setField(agent, "intentParser",
                new OperationIntentParser(new ObjectMapper()));
        ReflectionTestUtils.setField(agent, "intentValidator",
                new FileSearchIntentValidator());
        ReflectionTestUtils.setField(agent, "fileSearchService", fileSearchService);
        ReflectionTestUtils.setField(agent, "clientFactory", clientFactory);
        ReflectionTestUtils.setField(agent, "attachmentService", attachmentService);
        ReflectionTestUtils.setField(agent, "conversationService",
                mock(IConversationService.class));
        doReturn(new AbstractAgent.PersistedExchange("user-message", assistant))
                .when(agent).persistFinalExchange(
                        anyString(), any(AgentChatRequestDTO.class), anyString(), anyString(),
                        anyLong(), anyString(), anyLong(), anyList());

        AgentChatResponseVO response = agent.process(
                "conversation",
                AgentChatRequestDTO.builder()
                        .question("查找最近的三张图片")
                        .deviceId("11111111-1111-4111-8111-111111111111")
                        .build(),
                10L,
                null,
                20L,
                "ACCOUNT"
        );

        assertEquals("FILE_LIST", response.getResponseType());
        assertEquals(AgentTypeEnum.FIND, response.getRoute());
        assertEquals(3, response.getFiles().size());
        assertEquals("user-message", response.getUserMessageId());
        assertNotNull(response.getAssistantMessage());
        assertFalse(response.getAnswer().startsWith("{"));
        verify(fileSearchService).searchForFind(
                org.mockito.ArgumentMatchers.argThat(params ->
                        params.getLimit() == 3
                                && params.getSortField() == FileQuerySortField.MODIFIED_AT
                                && params.getSortDirection() == FileQuerySortDirection.DESC
                                && "IMAGE".equals(params.getFileType())),
                eq(10L)
        );
    }

    private FmCloudFileIndex file(int index) {
        FmCloudFileIndex file = new FmCloudFileIndex();
        file.setId((long) index);
        file.setFileUid("00000000-0000-4000-8000-" + String.format("%012d", index));
        file.setLocalFileId((long) index);
        file.setDisplayName("image-" + index + ".jpg");
        file.setExtension("jpg");
        file.setCategory("IMAGE");
        file.setModifiedAtMillis(1_000L - index);
        return file;
    }
}
