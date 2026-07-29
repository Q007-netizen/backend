package com.filemate.server.service;

import com.filemate.server.domain.dto.FileQueryPlanModelDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

/**
 * 第一阶段模型输出的严格 JSON 解析器。
 */
@Component
@RequiredArgsConstructor
public class FileQueryPlanOutputParser {

    private final ObjectMapper objectMapper;

    public FileQueryPlanModelDTO parse(String rawOutput) {
        if (rawOutput == null || rawOutput.isBlank()) {
            throw invalidOutput();
        }

        try {
            return objectMapper.readerFor(FileQueryPlanModelDTO.class)
                    // 即使全局 ObjectMapper 将来放宽，这个安全边界仍拒绝额外字段和尾随 JSON。
                    .with(
                            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                            DeserializationFeature.FAIL_ON_TRAILING_TOKENS
                    )
                    .readValue(stripCodeFence(rawOutput.trim()));
        } catch (JacksonException exception) {
            throw invalidOutput();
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
        throw invalidOutput();
    }

    private BusinessException invalidOutput() {
        return new BusinessException(ApiErrorCode.AI_QUERY_PLANNER_OUTPUT_INVALID);
    }
}
