package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 第一阶段自然语言文件查询计划请求。
 */
@Data
public class FileQueryPlanRequestDTO {

    @NotBlank
    @Pattern(
            regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-"
                    + "[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
            message = "必须是合法 UUID"
    )
    private String clientRequestId;

    @NotBlank
    @Size(max = 2_000)
    private String content;

    @NotBlank
    @Size(max = 35)
    private String locale;

    @NotBlank
    @Size(max = 64)
    private String timezone;

    @NotBlank
    @Size(max = 64)
    private String clientNow;
}
