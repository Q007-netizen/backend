package com.filemate.server.support.agent;

import com.filemate.server.domain.dto.AgentChatRequestDTO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stable fingerprint for /messages/chat idempotency checks. */
@Component
@RequiredArgsConstructor
public class AgentChatRequestFingerprint {

    private final ObjectMapper objectMapper;

    public String of(AgentChatRequestDTO request) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("question", request.getQuestion() == null ? null : request.getQuestion().trim());
        value.put("deviceId", request.getDeviceId());
        value.put("selectedFileUids", nullToEmpty(request.getSelectedFileUids()));
        value.put("attachmentIds", nullToEmpty(request.getAttachmentIds()));
        value.put("assistantTone", request.getAssistantTone());
        value.put("customToneInstruction", request.getCustomToneInstruction());
        value.put("clientRequestId", request.getClientRequestId());
        value.put("locale", request.getLocale());
        value.put("timezone", request.getTimezone());
        value.put("clientNow", request.getClientNow());
        value.put("activityQueryPlanId", request.getActivityQueryPlanId());
        value.put("activityCandidates", nullToEmpty(request.getActivityCandidates()));
        value.put("virtualCategories", nullToEmpty(request.getVirtualCategories()));
        try {
            byte[] encoded = objectMapper.writeValueAsBytes(value);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(encoded);
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception exception) {
            throw new BusinessException(ApiErrorCode.VALIDATION_ERROR, "无法生成聊天请求幂等指纹");
        }
    }

    private List<?> nullToEmpty(List<?> value) {
        return value == null ? List.of() : value;
    }
}
