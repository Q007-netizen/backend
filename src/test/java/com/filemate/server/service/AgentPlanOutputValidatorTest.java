package com.filemate.server.service;

import com.filemate.server.domain.dto.AgentModelOutputDTO;
import com.filemate.server.domain.dto.CandidateFileDTO;
import com.filemate.server.enums.AgentAction;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentPlanOutputValidatorTest {

    private final AgentPlanOutputValidator validator = new AgentPlanOutputValidator();

    @Test
    void mutationUsesCandidateAllowlistAndForcesConfirmation() {
        AgentModelOutputDTO.Plan plan = plan(AgentAction.MOVE_TO_TRASH, List.of(101L));
        plan.setRequiresConfirmation(false);

        AgentPlanOutputValidator.ValidatedAgentPlan result =
                validator.validate(plan, List.of(candidate(101L)), "ANSWER_AND_PLAN");

        assertEquals(List.of(101L), result.affectedFileIds());
        assertTrue(result.requiresConfirmation());
    }

    @Test
    void rejectsOutsideCandidateDuplicateAndMissingMutationFiles() {
        assertInvalid(plan(AgentAction.RENAME, List.of(999L)), List.of(candidate(101L)));
        assertInvalid(plan(AgentAction.RENAME, List.of(101L, 101L)), List.of(candidate(101L)));
        assertInvalid(plan(AgentAction.RENAME, List.of()), List.of(candidate(101L)));
    }

    @Test
    void rejectsMissingSummaryOrPlanOnlyWithoutPlan() {
        AgentModelOutputDTO.Plan blankSummary =
                plan(AgentAction.SEARCH, List.of(101L));
        blankSummary.setSummary(" ");
        assertInvalid(blankSummary, List.of(candidate(101L)));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> validator.validate(null, List.of(candidate(101L)), "PLAN_ONLY")
        );
        assertEquals(ApiErrorCode.AGENT_OUTPUT_INVALID, exception.getErrorCode());
    }

    @Test
    void answerOnlyNeverCreatesPlan() {
        assertNull(validator.validate(
                plan(AgentAction.MOVE_TO_TRASH, List.of(101L)),
                List.of(candidate(101L)),
                "ANSWER_ONLY"
        ));
    }

    private void assertInvalid(
            AgentModelOutputDTO.Plan plan,
            List<CandidateFileDTO> candidates
    ) {
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> validator.validate(plan, candidates, "ANSWER_AND_PLAN")
        );
        assertEquals(ApiErrorCode.AGENT_OUTPUT_INVALID, exception.getErrorCode());
    }

    private static AgentModelOutputDTO.Plan plan(AgentAction action, List<Long> fileIds) {
        AgentModelOutputDTO.Plan plan = new AgentModelOutputDTO.Plan();
        plan.setAction(action);
        plan.setSummary("操作计划");
        plan.setAffectedFileIds(fileIds);
        return plan;
    }

    private static CandidateFileDTO candidate(Long id) {
        CandidateFileDTO candidate = new CandidateFileDTO();
        candidate.setLocalId(id);
        candidate.setDisplayName("file-" + id);
        return candidate;
    }
}
