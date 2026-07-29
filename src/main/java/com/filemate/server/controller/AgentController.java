package com.filemate.server.controller;

import com.filemate.server.domain.dto.PlanDecisionDTO;
import com.filemate.server.domain.dto.PlanExecutionStartDTO;
import com.filemate.server.domain.dto.PlanResultDTO;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.domain.vo.PlanExecutionStartVO;
import com.filemate.server.service.IAgentPlanService;
import com.filemate.server.utils.RequestContext;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/agent/plans")
public class AgentController {

    private final IAgentPlanService agentPlanService;

    public AgentController(IAgentPlanService agentPlanService) {
        this.agentPlanService = agentPlanService;
    }

    /**
     * 创建计划。
     */
    @PostMapping("/{planId}/decision")
    public ApiEnvelope<Void> decide(
            @PathVariable String planId,
            @Valid @RequestBody PlanDecisionDTO request,
            Authentication auth
    ) {
        agentPlanService.decide(
                planId,
                request,
                getPrincipalId(auth),
                getPrincipalType(auth)
        );
        return ApiEnvelope.success(RequestContext.getRequestId());
    }

    /**
     * Android 在修改本地文件前认领计划执行权。
     */
    @PostMapping("/{planId}/execution")
    public ApiEnvelope<PlanExecutionStartVO> startExecution(
            @PathVariable String planId,
            @Valid @RequestBody PlanExecutionStartDTO request,
            Authentication auth
    ) {
        PlanExecutionStartVO result = agentPlanService.startExecution(
                planId,
                request,
                getPrincipalId(auth),
                getPrincipalType(auth)
        );
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }

    /**
     * 汇报计划结果。
     */
    @PostMapping("/{planId}/result")
    public ApiEnvelope<Void> reportResult(
            @PathVariable String planId,
            @Valid @RequestBody PlanResultDTO request,
            Authentication auth
    ) {
        agentPlanService.reportResult(
                planId,
                request,
                getPrincipalId(auth),
                getPrincipalType(auth)
        );
        return ApiEnvelope.success(RequestContext.getRequestId());
    }

    private Long getPrincipalId(Authentication auth) {
        return Long.parseLong(auth.getName());
    }

    private String getPrincipalType(Authentication auth) {
        return (String) auth.getDetails();
    }
}
