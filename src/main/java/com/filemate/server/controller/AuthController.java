package com.filemate.server.controller;

import com.filemate.server.domain.dto.AuthResultDTO;
import com.filemate.server.domain.dto.GuestSessionDTO;
import com.filemate.server.domain.dto.LoginDTO;
import com.filemate.server.domain.dto.RefreshTokenDTO;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.domain.vo.AuthVO;
import com.filemate.server.service.IAuthService;
import com.filemate.server.utils.RequestContext;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final IAuthService authService;

    /**
     * 登录。
     */
    @PostMapping("/login")
    @SecurityRequirements
    public ApiEnvelope<AuthVO> login(@Valid @RequestBody LoginDTO request) {
        AuthResultDTO result = authService.login(
                request.getUsername(), request.getPassword(),
                request.getInstallationId(), request.getDeviceName()
        );
        return ApiEnvelope.success(toResponse(result), RequestContext.getRequestId());
    }

    /**
     * 游客登录
     */
    @PostMapping("/guest-session")
    @SecurityRequirements
    public ApiEnvelope<AuthVO> guestSession(@Valid @RequestBody GuestSessionDTO request) {
        AuthResultDTO result = authService.createGuestSession(
                request.getInstallationId(), request.getDeviceName()
        );
        return ApiEnvelope.success(toResponse(result), RequestContext.getRequestId());
    }

    /**
     * 刷新会话。
     */
    @PostMapping("/refresh")
    @SecurityRequirements
    public ApiEnvelope<AuthVO> refresh(@Valid @RequestBody RefreshTokenDTO request) {
        AuthResultDTO result = authService.refresh(request.getRefreshToken());
        return ApiEnvelope.success(toResponse(result), RequestContext.getRequestId());
    }

    /**
     * 登出。
     */
    @PostMapping("/logout")
    public ApiEnvelope<Void> logout(@Valid @RequestBody RefreshTokenDTO request) {
        authService.logout(request.getRefreshToken());
        return ApiEnvelope.success(RequestContext.getRequestId());
    }


    /**
     * 创建响应对象。
     */
    private AuthVO toResponse(AuthResultDTO result) {
        return AuthVO.builder()
                .tokenType("Bearer")
                .accessToken(result.getAccessToken())
                .accessTokenExpiresIn(result.getAccessTokenTtlSeconds())
                .refreshToken(result.getRefreshToken())
                .refreshTokenExpiresIn(result.getRefreshTokenTtlSeconds())
                .principalType(result.getPrincipalType())
                .principalId(result.getPrincipalId())
                .displayName(result.getDisplayName())
                .usesServerAiKey(result.isServerAiKey())
                .build();
    }
}
