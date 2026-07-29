package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Android 第二阶段返回的时间线候选。后端只在本次请求中使用，不保存手机路径。
 */
@Data
public class ActivityCandidateDTO {

    @NotNull
    private Long activityId;

    @NotBlank
    @Size(max = 40)
    private String action;

    @NotBlank
    @Size(max = 255)
    private String fileName;

    @Size(max = 500)
    private String detail;

    @PositiveOrZero
    private long occurredAtMillis;

    private Long localFileId;

    @Size(max = 40)
    private String source;
}
