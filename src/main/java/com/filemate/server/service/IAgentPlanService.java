package com.filemate.server.service;

import com.filemate.server.domain.dto.PlanDecisionDTO;
import com.filemate.server.domain.dto.PlanExecutionStartDTO;
import com.filemate.server.domain.dto.PlanResultDTO;
import com.filemate.server.domain.vo.PlanExecutionStartVO;

public interface IAgentPlanService {

    void decide(String planId, PlanDecisionDTO request, Long principalId, String principalType);

    PlanExecutionStartVO startExecution(
            String planId,
            PlanExecutionStartDTO request,
            Long principalId,
            String principalType
    );

    void reportResult(String planId, PlanResultDTO request, Long principalId, String principalType);
}
