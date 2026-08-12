package com.filemate.server.support.agent;

import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.domain.po.FmMessageFileRef;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmMessageFileRefMapper;
import com.filemate.server.mapper.FmMessageMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentConversationContextServiceTest {

    @Test
    void includesFilesWithTheirMessagesWithoutExposingStableIdentity() {
        FmConversationMapper conversationMapper = mock(FmConversationMapper.class);
        FmMessageMapper messageMapper = mock(FmMessageMapper.class);
        FmMessageFileRefMapper referenceMapper = mock(FmMessageFileRefMapper.class);
        AgentConversationContextService service = new AgentConversationContextService(
                conversationMapper, messageMapper, referenceMapper);

        FmConversation conversation = new FmConversation();
        conversation.setId(7L);
        when(conversationMapper.selectOne(any())).thenReturn(conversation);

        FmMessage user = message(10L, "USER", "帮我找图片");
        FmMessage assistant = message(11L, "ASSISTANT", "找到了两个文件");
        // Database query is descending; the service restores chronological order.
        when(messageMapper.selectList(any())).thenReturn(List.of(assistant, user));

        FmMessageFileRef first = reference(11L, 0, "旅行\"照片.jpg", "SEARCH_RESULT");
        first.setDeviceId(88L);
        first.setFileIndexId(99L);
        first.setFileUidSnapshot("4b76df40-b4a1-4f6c-a9b2-a60ec685bd08");
        FmMessageFileRef second = reference(11L, 1, "海边\n照片.png", "OPERATION_TARGET");
        when(referenceMapper.selectList(any())).thenReturn(List.of(first, second));

        String context = service.buildRecentContext("conversation-public-id");

        assertTrue(context.indexOf("USER: 帮我找图片") < context.indexOf("ASSISTANT: 找到了两个文件"));
        assertTrue(context.contains("1. {\"name\":\"旅行\\\"照片.jpg\",\"referenceType\":\"SEARCH_RESULT\"}"));
        assertTrue(context.contains("2. {\"name\":\"海边 照片.png\",\"referenceType\":\"OPERATION_TARGET\"}"));
        assertTrue(context.contains("不得把它们当作文件身份"));
        assertFalse(context.contains("4b76df40-b4a1-4f6c-a9b2-a60ec685bd08"));
        assertFalse(context.contains("99"));
        assertFalse(context.contains("88"));
    }

    @Test
    void returnsEmptyContextForUnknownConversation() {
        FmConversationMapper conversationMapper = mock(FmConversationMapper.class);
        FmMessageMapper messageMapper = mock(FmMessageMapper.class);
        FmMessageFileRefMapper referenceMapper = mock(FmMessageFileRefMapper.class);
        when(conversationMapper.selectOne(any())).thenReturn(null);
        AgentConversationContextService service = new AgentConversationContextService(
                conversationMapper, messageMapper, referenceMapper);

        assertTrue(service.buildRecentContext("missing").isEmpty());
    }

    private static FmMessage message(Long id, String role, String content) {
        FmMessage message = new FmMessage();
        message.setId(id);
        message.setRole(role);
        message.setContent(content);
        message.setStatus("COMPLETED");
        return message;
    }

    private static FmMessageFileRef reference(
            Long messageId,
            int itemIndex,
            String fileName,
            String referenceType
    ) {
        FmMessageFileRef reference = new FmMessageFileRef();
        reference.setMessageId(messageId);
        reference.setItemIndex(itemIndex);
        reference.setFileNameSnapshot(fileName);
        reference.setReferenceType(referenceType);
        return reference;
    }
}
