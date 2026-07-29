package com.filemate.server.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前用户主体信息响应 VO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrincipalVO {

    /** 主体类型：ACCOUNT / GUEST */
    private String principalType;

    /** 显示名称 */
    private String displayName;

    /** 是否使用服务端 AI Key */
    private boolean usesServerAiKey;
}
