package com.filemate.server.domain.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 认证结果 DTO（Service 层内部传输）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthResultDTO {

    /** 访问令牌 */
    private String accessToken;

    /** 刷新令牌 */
    private String refreshToken;

    /** Access Token 有效期（秒） */
    private long accessTokenTtlSeconds;

    /** Refresh Token 有效期（秒） */
    private long refreshTokenTtlSeconds;

    /** 主体类型：ACCOUNT / GUEST */
    private String principalType;

    /** 当前认证主体的数据库 ID，客户端用它隔离账号级设备身份。 */
    private Long principalId;

    /** 显示名称 */
    private String displayName;

    /** 是否使用服务端 AI Key */
    private boolean serverAiKey;
}
