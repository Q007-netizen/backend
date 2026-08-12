package com.filemate.server.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.ActivityQueryPlanVO;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.service.IAgentActivityQueryPlannerService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ActivityAgentTest {

    @Test
    void returnsLocalActivityPlanAndAppliesDefaults() {
        IAgentActivityQueryPlannerService planner = mock(IAgentActivityQueryPlannerService.class);
        ActivityQueryPlanVO plan = ActivityQueryPlanVO.builder()
                .activityQueryPlanId("11111111-1111-4111-8111-111111111111")
                .keywords(List.of())
                .actions(List.of())
                .sources(List.of())
                .categories(List.of())
                .limit(10)
                .confidence(1.0)
                .build();
        when(planner.createPlan(any(), eq(null), eq(20L), eq("ACCOUNT"))).thenReturn(plan);

        ActivityAgent agent = new ActivityAgent();
        ReflectionTestUtils.setField(agent, "activityQueryPlannerService", planner);
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("查询昨天查看过的文件")
                .deviceId("22222222-2222-4222-8222-222222222222")
                .build();

        AgentChatResponseVO response = agent.process(
                "conversation", request, 10L, null, 20L, "ACCOUNT"
        );

        assertEquals("LOCAL_ACTIVITY_QUERY_PLAN", response.getResponseType());
        assertEquals(AgentTypeEnum.ACTIVITY, response.getRoute());
        assertEquals(plan, response.getActivityQueryPlan());
        verify(planner).createPlan(
                org.mockito.ArgumentMatchers.argThat((FileQueryPlanRequestDTO value) ->
                        "zh-CN".equals(value.getLocale())
                                && "Asia/Shanghai".equals(value.getTimezone())
                                && value.getClientRequestId() != null
                                && value.getClientNow() != null),
                eq(null), eq(20L), eq("ACCOUNT")
        );
    }

    @Test
    void rejectsInvalidTimezoneBeforeCallingPlanner() {
        ActivityAgent agent = new ActivityAgent();
        ReflectionTestUtils.setField(
                agent,
                "activityQueryPlannerService",
                mock(IAgentActivityQueryPlannerService.class)
        );
        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .question("昨天打开的文件")
                .deviceId("22222222-2222-4222-8222-222222222222")
                .timezone("Mars/Olympus")
                .build();

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> agent.process("conversation", request, 10L, null, 20L, "ACCOUNT")
        );
        assertEquals(ApiErrorCode.VALIDATION_ERROR, exception.getErrorCode());
    }
}
