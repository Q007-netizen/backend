package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.time.Instant;

@Data
public class PlanDecisionDTO {

    @NotBlank
    @Pattern(regexp = "^(CONFIRMED|REJECTED)$", message = "必须是 CONFIRMED 或 REJECTED")
    private String decision;

    @NotNull
    private Instant decidedAt;
}
