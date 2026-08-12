package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * Android 开始执行本地文件操作时提交的执行认领 ID。
 *
 * 同一 ID 可安全重试；另一个 ID 不能接管已经进入 EXECUTING 的计划。
 */
@Data
public class PlanExecutionStartDTO {

    @NotBlank
    @Pattern(
            regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-"
                    + "[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
            message = "执行认领 ID 必须是合法 UUID"
    )
    private String clientExecutionId;
}
