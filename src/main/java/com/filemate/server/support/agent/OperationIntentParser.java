package com.filemate.server.support.agent;

import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

/** 变更型智能体模型输出的共用严格 JSON 解析器。 */
@Component
@RequiredArgsConstructor
public class OperationIntentParser {

    private final ObjectMapper objectMapper;

    public <T> T parse(String rawOutput, Class<T> type) {
        if (rawOutput == null || rawOutput.isBlank()) {
            throw invalidOutput();
        }
        try {
            return objectMapper.readerFor(type)
                    .with(
                            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                            DeserializationFeature.FAIL_ON_TRAILING_TOKENS
                    )
                    .readValue(extractJson(rawOutput));
        } catch (JacksonException exception) {
            throw invalidOutput();
        }
    }

    private String extractJson(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int start = trimmed.indexOf('\n');
            int end = trimmed.lastIndexOf("```");
            if (start <= 0 || end <= start || !trimmed.substring(end + 3).trim().isEmpty()) {
                throw invalidOutput();
            }
            String fenceLanguage = trimmed.substring(3, start).trim();
            if (!fenceLanguage.isEmpty() && !"json".equalsIgnoreCase(fenceLanguage)) {
                throw invalidOutput();
            }
            trimmed = trimmed.substring(start + 1, end).trim();
        }
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw invalidOutput();
        }
        return trimmed;
    }

    private BusinessException invalidOutput() {
        return new BusinessException(
                ApiErrorCode.AGENT_OUTPUT_INVALID,
                "文件操作智能体返回的 JSON 不符合规范"
        );
    }
}
