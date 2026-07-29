package com.filemate.server.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 主体信息 DTO（Service 层内部传输）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrincipalInfoDTO {

    /** 主体类型：ACCOUNT / GUEST */
    private String principalType;

    /** 显示名称 */
    private String displayName;

    /** 是否使用服务端 AI Key */
    private boolean serverAiKey;
}
