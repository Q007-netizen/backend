package com.filemate.server.controller;

import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.ActivityQueryPlanVO;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.service.IAgentActivityQueryPlannerService;
import com.filemate.server.utils.RequestContext;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 第一阶段活动查询计划接口。
 */
@RestController
@RequestMapping("/api/v1/agent/activity-query-plans")
public class AgentActivityQueryController {

    private final IAgentActivityQueryPlannerService plannerService;

    public AgentActivityQueryController(IAgentActivityQueryPlannerService plannerService) {
        this.plannerService = plannerService;
    }

    @PostMapping
    public ApiEnvelope<ActivityQueryPlanVO> create(
            @Valid @RequestBody FileQueryPlanRequestDTO request,
            @RequestHeader(value = "X-DeepSeek-Api-Key", required = false)
            String deepSeekApiKey,
            Authentication authentication
    ) {
        ActivityQueryPlanVO result = plannerService.createPlan(
                request,
                deepSeekApiKey,
                Long.parseLong(authentication.getName()),
                (String) authentication.getDetails()
        );
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }
}
