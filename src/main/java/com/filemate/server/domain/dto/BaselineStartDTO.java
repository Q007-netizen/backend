package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
    @NotNull
    private Long expectedFileCount;

    @NotBlank
    @Pattern(regexp = "^[0-9a-f]{64}$")
    private String expectedDigest;

    @PositiveOrZero
    @NotNull
    private Long expectedCategoryCount;

    @PositiveOrZero
    @NotNull
    private Long expectedRelationCount;

    @Pattern(regexp = "^[0-9a-f]{64}$")
    private String expectedCategoryDigest;

    @Pattern(regexp = "^[0-9a-f]{64}$")
    private String expectedRelationDigest;
}
