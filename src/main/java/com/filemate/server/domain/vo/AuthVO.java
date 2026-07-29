package com.filemate.server.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 认证响应 VO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthVO {

    /** Token 类型 */
    private String tokenType;

    /** 访问令牌 */
    private String accessToken;

    /** Access Token 有效期（秒） */
    private long accessTokenExpiresIn;

    /** 刷新令牌 */
    private String refreshToken;

    /** Refresh Token 有效期（秒） */
    private long refreshTokenExpiresIn;

    /** 主体类型 */
    private String principalType;

    /** 当前认证主体 ID。 */
    private Long principalId;

    /** 显示名称 */
    private String displayName;

    /** 是否使用服务端 AI Key */
    private boolean usesServerAiKey;
}
