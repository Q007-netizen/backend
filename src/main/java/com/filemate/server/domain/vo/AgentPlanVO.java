package com.filemate.server.domain.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
@Builder
public class AgentPlanVO {
    private String planId;
    private String action;
    private String summary;
    private String reason;
    private List<Long> affectedFileIds;
    private Map<String, Object> parameters;
    private boolean requiresConfirmation;
    private String expiresAt;
}
