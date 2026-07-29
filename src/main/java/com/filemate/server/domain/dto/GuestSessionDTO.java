package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 访客会话请求 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GuestSessionDTO {

    /** 设备安装ID */
    @NotBlank
    private String installationId;

    /** 设备名称 */
    private String deviceName;
}
