package com.filemate.server.service;

import com.nimbusds.jwt.JWTClaimsSet;

import java.util.List;

/**
 * JWT 服务接口。
 */
public interface IJwtService {

    /** 签发 Access Token */
    String generateAccessToken(String subject, String principalType, List<String> scopes);

    /** 签发 Refresh Token（不透明随机字符串） */
    String generateRefreshToken();

    /** Access Token 有效期（秒） */
    long getAccessTokenTtlSeconds();

    /** Refresh Token 有效期（秒） */
    long getRefreshTokenTtlSeconds();

    /** 验证并解析 JWT，无效返回 null */
    JWTClaimsSet verifyAndParse(String token);
}
