package com.filemate.server.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class SyncChangesDTO {
    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String deviceId;
/**
 * 设备的生成 ID。
 */
    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String generationId;

    @NotEmpty
    @Size(max = 100)
    private List<@Valid Change> changes;

    @Data
    public static class Change {
        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
        private String clientChangeId;

        @Min(1)
        private long clientSequence;

        @NotBlank
        @Pattern(regexp = "^(FILE|ACTIVITY|CATEGORY|CATEGORY_FILE)$")
        private String entityType;

        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
        private String entityUid;

        @NotBlank
        @Pattern(regexp = "^(UPSERT|DELETE)$")
        private String operationType;

        @Min(1)
        private long clientVersion;

        @NotBlank
        @Pattern(regexp = "^[0-9a-f]{64}$")
        private String payloadHash;

        @NotNull
        private Map<String, Object> payload;
    }
}
