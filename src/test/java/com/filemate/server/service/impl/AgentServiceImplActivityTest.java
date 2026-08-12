package com.filemate.server.service.impl;

import com.filemate.server.agent.Agent;
import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.support.agent.AgentChatReplayService;
import com.filemate.server.support.agent.AgentRouteResultParser;
import com.filemate.server.service.IConversationService;
import com.filemate.server.service.IDeviceResolutionService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentServiceImplActivityTest {

    @Test
    void secondStageActivityRequestBypassesRouteModel() {
        AgentRouteResultParser routeParser = mock(AgentRouteResultParser.class);
        IDeviceResolutionService deviceResolution = mock(IDeviceResolutionService.class);
        IConversationService conversationService = mock(IConversationService.class);
        AgentChatReplayService replayService = mock(AgentChatReplayService.class);
        Agent activityAgent = mock(Agent.class);
        when(activityAgent.getAgentType()).thenReturn(AgentTypeEnum.ACTIVITY);

        AgentChatResponseVO expected = AgentChatResponseVO.builder()
                .responseType("ANSWER")
                .route(AgentTypeEnum.ACTIVITY)
                .answer("done")
                .files(List.of())
                .build();
        when(deviceResolution.resolveOwnedInternalId(any(), eq(20L), eq("ACCOUNT")))
                .thenReturn(10L);
        when(activityAgent.process(
                eq("conversation"), any(), eq(10L), eq(null), eq(20L), eq("ACCOUNT")))
                .thenReturn(expected);

        AgentServiceImpl service = new AgentServiceImpl(
                routeParser,
                deviceResolution,
                conversationService,
                replayService,
                List.of(activityAgent)
        );
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("查询昨天查看过的文件")
                .deviceId("22222222-2222-4222-8222-222222222222")
                .activityQueryPlanId("11111111-1111-4111-8111-111111111111")
                .activityCandidates(List.of())
                .build();

        AgentChatResponseVO actual = service.chat(
                request, "conversation", 20L, "ACCOUNT", null);

        assertSame(expected, actual);
        verify(routeParser, never()).parse(any());
        verify(activityAgent).process(
                eq("conversation"), eq(request), eq(10L), eq(null), eq(20L), eq("ACCOUNT"));
    }
}
