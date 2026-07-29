package com.filemate.server.service.impl;

import com.filemate.server.domain.dto.SendMessageDTO;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessage;
import com.filemate.server.domain.vo.AgentResponseVO;
import com.filemate.server.domain.vo.MessageVO;
import com.filemate.server.domain.vo.UsageVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmApiUsageLogMapper;
import com.filemate.server.mapper.FmAttachmentMapper;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmMessageMapper;
import com.filemate.server.service.AgentMessageReplayService;
import com.filemate.server.service.ActivityQueryPlanCache;
import com.filemate.server.service.AgentModelOutputParser;
import com.filemate.server.service.AgentPlanOutputValidator;
import com.filemate.server.service.AgentPromptBuilder;
import com.filemate.server.service.AgentStreamListener;
import com.filemate.server.service.DeepSeekClientFactory;
import com.filemate.server.service.FileQueryPlanCache;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentMessageServiceImplIdempotencyTest {

    @Test
    void matchingRetryReturnsPersistedResponseWithoutCallingModel() throws Exception {
        Fixture fixture = fixture();
        byte[] canonicalRequest = "same-request".getBytes();
        when(fixture.objectMapper().writeValueAsBytes(any())).thenReturn(canonicalRequest);
        fixture.userMessage().setRequestFingerprint(sha256(canonicalRequest));

        AgentResponseVO result = fixture.service().send(
                "conversation-public-id",
                fixture.request(),
                null,
                7L,
                "ACCOUNT"
        );

        assertSame(fixture.response(), result);
        verifyNoInteractions(fixture.clientFactory(), fixture.transactionTemplate());
    }

    @Test
    void reusedKeyWithDifferentRequestFingerprintIsRejected() throws Exception {
        Fixture fixture = fixture();
        when(fixture.objectMapper().writeValueAsBytes(any()))
                .thenReturn("changed-request".getBytes());
        fixture.userMessage().setRequestFingerprint("0".repeat(64));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> fixture.service().send(
                        "conversation-public-id",
                        fixture.request(),
                        null,
                        7L,
                        "ACCOUNT"
                )
        );

        assertEquals(ApiErrorCode.DUPLICATE_CLIENT_MESSAGE, exception.getErrorCode());
        verifyNoInteractions(fixture.clientFactory(), fixture.transactionTemplate());
    }

    @Test
    void streamingRetryReplaysEventsWithoutCallingModel() throws Exception {
        Fixture fixture = fixture();
        byte[] canonicalRequest = "same-request".getBytes();
        when(fixture.objectMapper().writeValueAsBytes(any())).thenReturn(canonicalRequest);
        fixture.userMessage().setRequestFingerprint(sha256(canonicalRequest));
        AgentStreamListener listener = mock(AgentStreamListener.class);

        fixture.service().stream(
                "conversation-public-id",
                fixture.request(),
                null,
                7L,
                "ACCOUNT",
                listener
        );

        verify(listener).onMessageCreated("user-public-id", "assistant-public-id");
        verify(listener).onContentDelta("原回答");
        verify(listener).onUsage(fixture.response().getUsage());
        verify(listener).onDone();
        verifyNoInteractions(fixture.clientFactory(), fixture.transactionTemplate());
    }

    private static Fixture fixture() {
        FmConversationMapper conversationMapper = mock(FmConversationMapper.class);
        FmMessageMapper messageMapper = mock(FmMessageMapper.class);
        FmAttachmentMapper attachmentMapper = mock(FmAttachmentMapper.class);
        FmAgentPlanMapper planMapper = mock(FmAgentPlanMapper.class);
        FmAgentPlanItemMapper planItemMapper = mock(FmAgentPlanItemMapper.class);
        FmApiUsageLogMapper usageLogMapper = mock(FmApiUsageLogMapper.class);
        DeepSeekClientFactory clientFactory = mock(DeepSeekClientFactory.class);
        ObjectMapper objectMapper = mock(ObjectMapper.class);
        AgentPromptBuilder promptBuilder = mock(AgentPromptBuilder.class);
        AgentModelOutputParser modelOutputParser = mock(AgentModelOutputParser.class);
        AgentPlanOutputValidator planOutputValidator = mock(AgentPlanOutputValidator.class);
        FileQueryPlanCache queryPlanCache = mock(FileQueryPlanCache.class);
        ActivityQueryPlanCache activityQueryPlanCache = mock(ActivityQueryPlanCache.class);
        AgentMessageReplayService replayService = mock(AgentMessageReplayService.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);

        FmConversation conversation = new FmConversation();
        conversation.setId(1L);
        conversation.setPublicId("conversation-public-id");
        conversation.setUserId(7L);
        conversation.setStatus("ACTIVE");
        when(conversationMapper.selectOne(any())).thenReturn(conversation);

        SendMessageDTO request = new SendMessageDTO();
        request.setClientMessageId("11111111-1111-1111-1111-111111111111");
        request.setContent("同一个问题");
        request.setResponseMode("ANSWER_ONLY");

        FmMessage user = new FmMessage();
        user.setId(10L);
        user.setPublicId("user-public-id");
        user.setContent(request.getContent());
        AgentResponseVO response = AgentResponseVO.builder()
                .userMessageId(user.getPublicId())
                .assistantMessage(MessageVO.builder()
                        .id("assistant-public-id")
                        .role("ASSISTANT")
                        .content("原回答")
                        .status("COMPLETED")
                        .build())
                .usage(UsageVO.builder()
                        .promptTokens(0)
                        .completionTokens(0)
                        .totalTokens(0)
                        .build())
                .build();
        when(replayService.find(1L, request.getClientMessageId()))
                .thenReturn(new AgentMessageReplayService.ReplayResult(user, response));

        AgentMessageServiceImpl service = new AgentMessageServiceImpl(
                conversationMapper,
                messageMapper,
                attachmentMapper,
                planMapper,
                planItemMapper,
                usageLogMapper,
                clientFactory,
                objectMapper,
                promptBuilder,
                modelOutputParser,
                planOutputValidator,
                queryPlanCache,
                activityQueryPlanCache,
                replayService,
                transactionTemplate
        );
        return new Fixture(
                service,
                request,
                user,
                response,
                clientFactory,
                objectMapper,
                transactionTemplate
        );
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value));
    }

    private record Fixture(
            AgentMessageServiceImpl service,
            SendMessageDTO request,
            FmMessage userMessage,
            AgentResponseVO response,
            DeepSeekClientFactory clientFactory,
            ObjectMapper objectMapper,
            TransactionTemplate transactionTemplate
    ) {
    }
}
