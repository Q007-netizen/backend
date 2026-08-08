package com.filemate.server.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class BaselineFilesDTO {
    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String deviceId;

    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String generationId;

    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String batchId;

    @NotEmpty
    @Size(max = 500)
    private List<@Valid FileItem> files;

    @Data
    public static class FileItem {
        @NotBlank
        @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
        private String fileUid;

        @NotNull
        private Long localFileId;

        @NotBlank
        @Size(max = 255)
        private String displayName;

        @Size(max = 24)
        private String extension;

        @Size(max = 160)
        private String mimeType;

        @NotBlank
        @Pattern(regexp = "^(DOCUMENT|PDF|WORD|EXCEL|PPT|TEXT|IMAGE|VIDEO|AUDIO|ARCHIVE|APK|CODE|OTHER)$")
        private String category;

        @NotNull
        @Min(0)
        private Long sizeBytes;

        @NotNull
        private Long modifiedAtMillis;

        @NotNull
        private Long discoveredAtMillis;

        @NotBlank
        @Pattern(regexp = "^(QQ|DOWNLOADS|DOCUMENTS|MEDIA_STORE|SAF|SHIZUKU|OTHER)$")
        private String sourceType;

        @Size(max = 120)
        private String parentDisplayName;

        @NotNull
        private Boolean favorite;

        @NotNull
        private Boolean processed;

        @NotBlank
        @Pattern(regexp = "^[0-9a-f]{64}$")
        private String metadataHash;

        @NotNull
        @Min(1)
        @Max(Long.MAX_VALUE)
        private Long clientVersion;
    }
}
