package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

@Data
public class BaselineStartDTO {
    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String deviceId;

    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String generationId;

    @PositiveOrZero
    private long expectedFileCount;

    @Pattern(regexp = "^[0-9a-f]{64}$")
    private String expectedDigest;
}
