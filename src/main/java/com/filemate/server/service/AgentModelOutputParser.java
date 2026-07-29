package com.filemate.server.service;

import com.filemate.server.domain.dto.AgentModelOutputDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

/**
 * 第二阶段回答与操作计划的严格 JSON 解析器。
 */
@Component
@RequiredArgsConstructor
public class AgentModelOutputParser {

    private final ObjectMapper objectMapper;

    public AgentModelOutputDTO parse(String rawOutput, String responseMode) {
        if (rawOutput == null || rawOutput.isBlank()) {
            throw invalid("Agent 返回了空内容");
        }
        String trimmed = rawOutput.trim();
        try {
            return objectMapper.readerFor(AgentModelOutputDTO.class)
                    .with(
                            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                            DeserializationFeature.FAIL_ON_TRAILING_TOKENS
                    )
                    .readValue(stripCodeFence(trimmed));
        } catch (JacksonException exception) {
            // 兼容旧模型的纯文本问答；疑似 JSON 的损坏输出不能降级绕过严格解析。
            if ("ANSWER_ONLY".equals(responseMode) && !looksLikeJson(trimmed)) {
                AgentModelOutputDTO fallback = new AgentModelOutputDTO();
                fallback.setAnswer(trimmed);
                return fallback;
            }
            throw invalid("Agent 返回的 JSON 不符合规范");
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
        throw invalid("Agent 返回了损坏的代码块");
    }

    private boolean looksLikeJson(String value) {
        return value.startsWith("{") || value.startsWith("[") || value.startsWith("```");
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ApiErrorCode.AGENT_OUTPUT_INVALID, message);
    }
}
