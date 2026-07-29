package com.filemate.server.service;

import com.filemate.server.domain.dto.AuthResultDTO;

/**
 * 认证服务接口。
 */
public interface IAuthService {

    /** 固定账号登录 */
    AuthResultDTO login(String username, String password, String installationId, String deviceName);

    /** 创建或恢复访客身份 */
    AuthResultDTO createGuestSession(String installationId, String deviceName);

    /** 刷新 Token */
    AuthResultDTO refresh(String rawRefreshToken);

    /** 退出登录，撤销 Refresh Token */
    void logout(String rawRefreshToken);
}
