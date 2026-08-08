package com.filemate.server.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
public class PlanResultDTO {

    @NotBlank
    @Pattern(
            regexp = "^(SUCCEEDED|PARTIAL_SUCCESS|FAILED)$",
            message = "必须是 SUCCEEDED、PARTIAL_SUCCESS 或 FAILED"
    )
    private String status;

    @NotNull
    @Valid
    private List<Item> items = new ArrayList<>();

    @NotNull
    private Instant completedAt;

    @Size(max = 64)
    private String errorCode;

    @Size(max = 500)
    private String message;

    @Data
    public static class Item {
        @NotNull
        private Long localFileId;
        private boolean success;
        @Size(max = 64)
        private String errorCode;
        @Size(max = 500)
        private String message;
    }
}
