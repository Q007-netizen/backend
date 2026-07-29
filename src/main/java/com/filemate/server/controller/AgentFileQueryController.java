package com.filemate.server.controller;

import com.filemate.server.domain.dto.FileQueryPlanRequestDTO;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.domain.vo.FileQueryPlanVO;
import com.filemate.server.service.IAgentFileQueryPlannerService;
import com.filemate.server.utils.RequestContext;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 第一阶段自然语言文件查询计划接口。
 */
@RestController
@RequestMapping("/api/v1/agent/file-query-plans")
public class AgentFileQueryController {

    private final IAgentFileQueryPlannerService plannerService;

    public AgentFileQueryController(IAgentFileQueryPlannerService plannerService) {
        this.plannerService = plannerService;
    }

    @PostMapping
    public ApiEnvelope<FileQueryPlanVO> create(
            @Valid @RequestBody FileQueryPlanRequestDTO request,
            @RequestHeader(value = "X-DeepSeek-Api-Key", required = false)
            String deepSeekApiKey,
            Authentication authentication
    ) {
        FileQueryPlanVO result = plannerService.createPlan(
                request,
                deepSeekApiKey,
                Long.parseLong(authentication.getName()),
                (String) authentication.getDetails()
        );
        return ApiEnvelope.success(result, RequestContext.getRequestId());
    }
}
