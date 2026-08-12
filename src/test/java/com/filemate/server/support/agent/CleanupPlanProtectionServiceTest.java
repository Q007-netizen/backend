package com.filemate.server.support.agent;

import com.filemate.server.domain.po.FmAgentPlan;
import com.filemate.server.domain.po.FmAgentPlanItem;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.mapper.FmAgentPlanItemMapper;
import com.filemate.server.mapper.FmAgentPlanMapper;
import com.filemate.server.mapper.FmConversationMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CleanupPlanProtectionServiceTest {

    @Test
    void returnsOnlyCurrentPrincipalDeviceItemsFromActivePlans() {
        FmConversationMapper conversations = mock(FmConversationMapper.class);
        FmAgentPlanMapper plans = mock(FmAgentPlanMapper.class);
        FmAgentPlanItemMapper items = mock(FmAgentPlanItemMapper.class);

        FmConversation conversation = new FmConversation();
        conversation.setId(10L);
        conversation.setUserId(7L);
        when(conversations.selectList(any())).thenReturn(List.of(conversation));

        FmAgentPlan plan = new FmAgentPlan();
        plan.setId(20L);
        plan.setConversationId(10L);
        plan.setStatus("EXECUTING");
        when(plans.selectList(any())).thenReturn(List.of(plan));

        FmAgentPlanItem item = new FmAgentPlanItem();
        item.setPlanId(20L);
        item.setDeviceId(42L);
        item.setLocalFileId(3L);
        item.setFileUid("00000000-0000-4000-8000-000000000003");
        when(items.selectList(any())).thenReturn(List.of(item));

        CleanupPlanProtectionService service = new CleanupPlanProtectionService(
                conversations, plans, items);

        Set<CleanupSuggestionRuleEngine.FileIdentity> result =
                service.findProtectedIdentities(42L, 7L, "ACCOUNT");

        assertEquals(1, result.size());
        assertTrue(result.contains(new CleanupSuggestionRuleEngine.FileIdentity(
                42L, "00000000-0000-4000-8000-000000000003", 3L)));
    }

    @Test
    void unsupportedPrincipalTypeDoesNotFallBackToGuest() {
        CleanupPlanProtectionService service = new CleanupPlanProtectionService(
                mock(FmConversationMapper.class), mock(FmAgentPlanMapper.class),
                mock(FmAgentPlanItemMapper.class));

        assertTrue(service.findProtectedIdentities(42L, 7L, "UNKNOWN").isEmpty());
    }
}
