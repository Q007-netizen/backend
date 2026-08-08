package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 候选文件DTO
 */
@Data
public class CandidateFileDTO {

    @NotNull
    private Long localId;

    @NotBlank
    @Size(max = 255)
    private String displayName;

    @Size(max = 160)
    private String mimeType;

    @PositiveOrZero
    private long sizeBytes;

    private long modifiedAtMillis;

    @Size(max = 80)
    private String category;

    private boolean favorite;

    @Size(max = 500)
    private String note;

    @Size(max = 120)
    private String parentDisplayName;
}
