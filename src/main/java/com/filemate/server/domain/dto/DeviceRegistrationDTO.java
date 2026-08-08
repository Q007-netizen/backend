package com.filemate.server.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class DeviceRegistrationDTO {
    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String deviceId;

    @NotBlank
    @Pattern(regexp = "^[0-9a-fA-F-]{36}$")
    private String generationId;

    @NotBlank
    @Size(max = 120)
    private String deviceName;

    @NotBlank
    @Pattern(regexp = "^ANDROID$")
    private String platform;

    @NotBlank
    @Size(max = 40)
    private String appVersion;
}
