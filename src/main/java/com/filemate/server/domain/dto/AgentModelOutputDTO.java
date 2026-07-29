package com.filemate.server.domain.dto;

import com.filemate.server.enums.AgentAction;
import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
public class AgentModelOutputDTO {
    private String answer;
    private Plan plan;

    @Data
    public static class Plan {
        private AgentAction action;
        private String summary;
        private String reason;
        private List<Long> affectedFileIds = new ArrayList<>();
        private Map<String, Object> parameters = new LinkedHashMap<>();
        private Boolean requiresConfirmation;
    }
}
