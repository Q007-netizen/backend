package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.ActivityQueryPlanModelDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class ActivityQueryPlanOutputParser {

    private final ObjectMapper objectMapper;

    public ActivityQueryPlanModelDTO parse(String rawOutput) {
        if (rawOutput == null || rawOutput.isBlank()) {
            throw invalid();
        }
        try {
            return objectMapper.readerFor(ActivityQueryPlanModelDTO.class)
                    .with(
                            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                            DeserializationFeature.FAIL_ON_TRAILING_TOKENS
                    )
                    .readValue(stripCodeFence(rawOutput.trim()));
        } catch (JacksonException exception) {
            throw invalid();
        }
    }

    private String stripCodeFence(String value) {
        if (!value.startsWith("```")) {
            return value;
        }
        int firstLine = value.indexOf('\n');
        int lastFence = value.lastIndexOf("```");
        if (firstLine >= 0 && lastFence > firstLine) {
            return value.substring(firstLine + 1, lastFence).trim();
        }
        throw invalid();
    }

    private BusinessException invalid() {
        return new BusinessException(ApiErrorCode.AI_QUERY_PLANNER_OUTPUT_INVALID);
    }
}
