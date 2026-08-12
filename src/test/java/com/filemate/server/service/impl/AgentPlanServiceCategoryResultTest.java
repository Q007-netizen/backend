package com.filemate.server.service.impl;

import com.filemate.server.domain.dto.PlanResultDTO;
import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.service.impl.AgentPlanServiceImpl;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentPlanServiceCategoryResultTest {

    @Test
    void acceptsZeroItemCategoryCreationSuccess() {
        Fixture fixture = fixture();
        PlanResultDTO result = result("SUCCEEDED", null);

        fixture.service().reportResult("plan-id", result, 20L, "ACCOUNT");

        assertEquals("SUCCEEDED", fixture.plan().getStatus());
        verify(fixture.planMapper()).updateById(fixture.plan());
    }

    @Test
    void categoryCreationFailureRequiresPlanLevelErrorCode() {
        Fixture fixture = fixture();
        PlanResultDTO result = result("FAILED", null);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> fixture.service().reportResult("plan-id", result, 20L, "ACCOUNT")
        );

        assertEquals(ApiErrorCode.VALIDATION_ERROR, exception.getErrorCode());
    }

    private Fixture fixture() {
        FmAgentPlanMapper planMapper = mock(FmAgentPlanMapper.class);
        FmAgentPlanItemMapper itemMapper = mock(FmAgentPlanItemMapper.class);
        FmConversationMapper conversationMapper = mock(FmConversationMapper.class);
        FmAgentPlan plan = new FmAgentPlan();
        plan.setId(1L);
        plan.setPublicId("plan-id");
        plan.setConversationId(2L);
        plan.setActionType("CREATE_VIRTUAL_CATEGORY");
        plan.setStatus("EXECUTING");
        FmConversation conversation = new FmConversation();
        conversation.setId(2L);
        conversation.setUserId(20L);

        when(planMapper.selectOne(any())).thenReturn(plan);
        when(conversationMapper.selectById(2L)).thenReturn(conversation);
        when(itemMapper.selectList(any())).thenReturn(List.of());

        AgentPlanServiceImpl service = new AgentPlanServiceImpl(
                planMapper, itemMapper, conversationMapper, new ObjectMapper()
        );
        return new Fixture(service, planMapper, plan);
    }

    private PlanResultDTO result(String status, String errorCode) {
        PlanResultDTO result = new PlanResultDTO();
        result.setStatus(status);
        result.setItems(List.of());
        result.setCompletedAt(Instant.parse("2026-08-05T02:00:00Z"));
        result.setErrorCode(errorCode);
        return result;
    }

    private record Fixture(
            AgentPlanServiceImpl service,
            FmAgentPlanMapper planMapper,
            FmAgentPlan plan
    ) {}
}
