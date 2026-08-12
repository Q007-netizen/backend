package com.filemate.server.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.domain.po.FmCloudFileIndex;
import com.filemate.server.domain.vo.AgentChatResponseVO;
import com.filemate.server.domain.vo.AgentPlanVO;
import com.filemate.server.enums.AgentAction;
import com.filemate.server.enums.AgentTypeEnum;
import com.filemate.server.support.agent.AgentPlanOutputValidator;
import com.filemate.server.support.agent.OperationPlanPersistenceService;
import com.filemate.server.support.agent.OperationTargetResolver;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeleteFileAgentTest {

    @Test
    void selectedFileUidsBypassModelAndCreateConfirmationPlan() {
        String fileUid = "11111111-1111-4111-8111-111111111111";
        FmCloudFileIndex file = new FmCloudFileIndex();
        file.setId(201L);
        file.setDeviceId(10L);
        file.setFileUid(fileUid);
        file.setLocalFileId(101L);
        file.setDisplayName("周报.pdf");
        file.setExtension("pdf");

        OperationTargetResolver resolver = mock(OperationTargetResolver.class);
        when(resolver.resolveSelected(List.of(fileUid), 10L)).thenReturn(List.of(file));

        DeleteFileAgent agent = spy(new DeleteFileAgent());
        ReflectionTestUtils.setField(agent, "targetResolver", resolver);
        ReflectionTestUtils.setField(agent, "planOutputValidator", new AgentPlanOutputValidator());

        AgentPlanVO storedPlan = AgentPlanVO.builder()
                .planId("22222222-2222-4222-8222-222222222222")
                .action("MOVE_TO_TRASH")
                .summary("移入安全回收站")
                .affectedFileIds(List.of(101L))
                .parameters(Map.of())
                .requiresConfirmation(true)
                .expiresAt("2026-08-05T12:00:00Z")
                .build();
        doReturn(new OperationPlanPersistenceService.PersistedOperationPlan(
                "user-message", null, storedPlan))
                .when(agent).persistFinalPlanExchange(
                anyString(),
                any(AgentChatRequestDTO.class),
                anyString(),
                anyLong(),
                anyString(),
                anyLong(),
                anyList(),
                any(AgentPlanOutputValidator.ValidatedAgentPlan.class)
        );

        AgentChatRequestDTO request = AgentChatRequestDTO.builder()
                .clientMessageId("44444444-4444-4444-8444-444444444444")
                .question("删除选中的文件")
                .deviceId("33333333-3333-4333-8333-333333333333")
                .selectedFileUids(List.of(fileUid))
                .build();
        AgentChatResponseVO response = agent.process(
                "conversation-id",
                request,
                10L,
                null,
                20L,
                "ACCOUNT"
        );

        assertEquals("CONFIRMATION_REQUIRED", response.getResponseType());
        assertEquals(AgentTypeEnum.DELETE_FILE, response.getRoute());
        assertEquals(storedPlan, response.getPlan());
        assertEquals(fileUid, response.getFiles().get(0).getFileUid());
        assertTrue(response.getPlan().isRequiresConfirmation());
        assertEquals(AgentAction.MOVE_TO_TRASH.name(), response.getPlan().getAction());
        verify(resolver).resolveSelected(List.of(fileUid), 10L);
    }
}
