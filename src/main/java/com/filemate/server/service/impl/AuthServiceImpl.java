package com.filemate.server.service.impl;

import com.filemate.server.domain.dto.AuthResultDTO;
import com.filemate.server.domain.po.FmGuestIdentity;
import com.filemate.server.domain.po.FmRefreshToken;
import com.filemate.server.domain.po.FmUser;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.enums.AuthAuditEvent;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.mapper.FmGuestIdentityMapper;
import com.filemate.server.mapper.FmRefreshTokenMapper;
import com.filemate.server.mapper.FmUserMapper;
import com.filemate.server.service.IAuthAuditService;
import com.filemate.server.service.IAuthService;
import com.filemate.server.service.IJwtService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements IAuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);
    private static final int MAX_FAILED_LOGIN = 5;
    private static final long LOCK_DURATION_SECONDS = 900;

    private final FmUserMapper userMapper;
    private final FmGuestIdentityMapper guestMapper;
    private final FmRefreshTokenMapper refreshTokenMapper;
    private final IJwtService jwtService;
    private final IAuthAuditService authAuditService;
    private final PasswordEncoder passwordEncoder;

    @Value("${filemate.guest-id-pepper}")
    private String guestIdPepper;

    // ==================== 登录 ====================

    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthResultDTO login(String username, String password, String installationId, String deviceName) {
        FmUser user = userMapper.selectOne(
                new LambdaQueryWrapper<FmUser>().eq(FmUser::getUsername, username)
        );

        if (user == null) {
            authAuditService.record(null, username, AuthAuditEvent.LOGIN_FAILED, "BAD_CREDENTIALS");
            throw new BusinessException(ApiErrorCode.LOGIN_FAILED);
        }

        if ("LOCKED".equals(user.getStatus())) {
            if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(Instant.now())) {
                authAuditService.record(user.getId(), username,
                        AuthAuditEvent.LOGIN_FAILED, "ACCOUNT_LOCKED");
                throw new BusinessException(ApiErrorCode.ACCOUNT_LOCKED);
            }
            user.setStatus("ACTIVE");
            user.setFailedLoginCount(0);
            user.setLockedUntil(null);
        }

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            int fails = user.getFailedLoginCount() + 1;
            user.setFailedLoginCount(fails);
            if (fails >= MAX_FAILED_LOGIN) {
                user.setStatus("LOCKED");
                user.setLockedUntil(Instant.now().plusSeconds(LOCK_DURATION_SECONDS));
                log.warn("Account locked after {} failed attempts: username(masked)={}",
                        fails, maskUsername(username));
            }
            userMapper.updateById(user);
            authAuditService.record(user.getId(), username, AuthAuditEvent.LOGIN_FAILED,
                    fails >= MAX_FAILED_LOGIN ? "ACCOUNT_LOCKED" : "BAD_CREDENTIALS");
            throw new BusinessException(ApiErrorCode.LOGIN_FAILED);
        }

        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(Instant.now());
        userMapper.updateById(user);

        String accessToken = jwtService.generateAccessToken(
                String.valueOf(user.getId()), "ACCOUNT",
                List.of("conversation:read", "conversation:write", "agent:use")
        );
        String refreshToken = jwtService.generateRefreshToken();
        saveRefreshToken(user.getId(), null, refreshToken, deviceName, null);
        authAuditService.record(user.getId(), username, AuthAuditEvent.LOGIN_SUCCESS, null);

        log.info("Login success: userId={}", user.getId());

        return AuthResultDTO.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .accessTokenTtlSeconds(jwtService.getAccessTokenTtlSeconds())
                .refreshTokenTtlSeconds(jwtService.getRefreshTokenTtlSeconds())
                .principalType("ACCOUNT")
                .principalId(user.getId())
                .displayName(user.getDisplayName())
                .serverAiKey(true)
                .build();
    }

    @Override
    @Transactional
    public AuthResultDTO createGuestSession(String installationId, String deviceName) {
        String hash = sha256(installationId + guestIdPepper);

        FmGuestIdentity guest = guestMapper.selectOne(
                new LambdaQueryWrapper<FmGuestIdentity>().eq(FmGuestIdentity::getInstallationHash, hash)
        );

        if (guest == null) {
            guest = new FmGuestIdentity();
            guest.setInstallationHash(hash);
            guest.setDisplayName("访客");
            guest.setStatus("ACTIVE");
            guest.setFirstSeenAt(Instant.now());
            guest.setLastSeenAt(Instant.now());
            guestMapper.insert(guest);
            log.info("Guest created: id={}", guest.getId());
        } else {
            guest.setLastSeenAt(Instant.now());
            guestMapper.updateById(guest);
            log.info("Guest resumed: id={}", guest.getId());
        }

        String accessToken = jwtService.generateAccessToken(
                String.valueOf(guest.getId()), "GUEST",
                List.of("conversation:read", "conversation:write", "agent:use")
        );
        String refreshToken = jwtService.generateRefreshToken();

        saveRefreshToken(null, guest.getId(), refreshToken, deviceName, null);

        return AuthResultDTO.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .accessTokenTtlSeconds(jwtService.getAccessTokenTtlSeconds())
                .refreshTokenTtlSeconds(jwtService.getRefreshTokenTtlSeconds())
                .principalType("GUEST")
                .principalId(guest.getId())
                .displayName(guest.getDisplayName())
                .serverAiKey(false)
                .build();
    }

    // ==================== 刷新 ====================

    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthResultDTO refresh(String rawRefreshToken) {
        String tokenHash = sha256(rawRefreshToken);

        FmRefreshToken stored = refreshTokenMapper.findActiveByHash(tokenHash);
        if (stored == null) {
            FmRefreshToken revoked = refreshTokenMapper.selectOne(
                    new LambdaQueryWrapper<FmRefreshToken>().eq(FmRefreshToken::getTokenHash, tokenHash)
            );
            if (revoked != null && revoked.getRevokedAt() != null) {
                revokeTokenFamily(revoked.getTokenFamilyId(), "REPLAY");
                authAuditService.record(revoked.getUserId(), null,
                        AuthAuditEvent.REFRESH_REPLAY, "TOKEN_REPLAY");
                log.warn("Refresh token replay detected: familyId={}", revoked.getTokenFamilyId());
            }
            throw new BusinessException(ApiErrorCode.REFRESH_TOKEN_REPLAY);
        }

        stored.setRevokedAt(Instant.now());
        stored.setRevokeReason("ROTATED");

        String newRefreshToken = jwtService.generateRefreshToken();

        Long userId = stored.getUserId();
        Long guestId = stored.getGuestId();
        String principalType;
        String displayName;
        boolean serverAiKey;

        if (userId != null) {
            FmUser user = userMapper.selectById(userId);
            principalType = "ACCOUNT";
            displayName = user.getDisplayName();
            serverAiKey = true;
        } else {
            FmGuestIdentity guest = guestMapper.selectById(guestId);
            principalType = "GUEST";
            displayName = guest.getDisplayName();
            serverAiKey = false;
        }

        String accessToken = jwtService.generateAccessToken(
                userId != null ? String.valueOf(userId) : String.valueOf(guestId),
                principalType,
                List.of("conversation:read", "conversation:write", "agent:use")
        );

        FmRefreshToken newToken = new FmRefreshToken();
        newToken.setUserId(userId);
        newToken.setGuestId(guestId);
        newToken.setTokenHash(sha256(newRefreshToken));
        newToken.setTokenFamilyId(stored.getTokenFamilyId());
        newToken.setDeviceName(stored.getDeviceName());
        newToken.setClientVersion(stored.getClientVersion());
        newToken.setExpiresAt(Instant.now().plusSeconds(jwtService.getRefreshTokenTtlSeconds()));
        refreshTokenMapper.insert(newToken);

        stored.setReplacedByTokenHash(newToken.getTokenHash());
        refreshTokenMapper.updateById(stored);
        authAuditService.record(userId, null, AuthAuditEvent.REFRESH, null);

        return AuthResultDTO.builder()
                .accessToken(accessToken)
                .refreshToken(newRefreshToken)
                .accessTokenTtlSeconds(jwtService.getAccessTokenTtlSeconds())
                .refreshTokenTtlSeconds(jwtService.getRefreshTokenTtlSeconds())
                .principalType(principalType)
                .principalId(userId != null ? userId : guestId)
                .displayName(displayName)
                .serverAiKey(serverAiKey)
                .build();
    }

    // ==================== 退出 ====================

    @Override
    @Transactional
    public void logout(String rawRefreshToken) {
        String tokenHash = sha256(rawRefreshToken);
        FmRefreshToken stored = refreshTokenMapper.selectOne(
                new LambdaQueryWrapper<FmRefreshToken>().eq(FmRefreshToken::getTokenHash, tokenHash)
        );
        if (stored != null && stored.getRevokedAt() == null) {
            stored.setRevokedAt(Instant.now());
            stored.setRevokeReason("LOGOUT");
            refreshTokenMapper.updateById(stored);
            authAuditService.record(stored.getUserId(), null, AuthAuditEvent.LOGOUT, null);
        }
    }

    // ==================== 内部方法 ====================

    private void saveRefreshToken(Long userId, Long guestId, String rawToken,
                                   String deviceName, String clientVersion) {
        FmRefreshToken token = new FmRefreshToken();
        token.setUserId(userId);
        token.setGuestId(guestId);
        token.setTokenHash(sha256(rawToken));
        token.setTokenFamilyId(UUID.randomUUID().toString());
        token.setDeviceName(deviceName);
        token.setClientVersion(clientVersion);
        token.setExpiresAt(Instant.now().plusSeconds(jwtService.getRefreshTokenTtlSeconds()));
        token.setCreatedAt(Instant.now());
        refreshTokenMapper.insert(token);
    }

    private void revokeTokenFamily(String familyId, String reason) {
        List<FmRefreshToken> tokens = refreshTokenMapper.selectList(
                new LambdaQueryWrapper<FmRefreshToken>()
                        .eq(FmRefreshToken::getTokenFamilyId, familyId)
                        .isNull(FmRefreshToken::getRevokedAt)
        );
        Instant now = Instant.now();
        for (FmRefreshToken t : tokens) {
            t.setRevokedAt(now);
            t.setRevokeReason(reason);
            refreshTokenMapper.updateById(t);
        }
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String maskUsername(String username) {
        if (username == null || username.length() <= 2) return "***";
        return username.charAt(0) + "***" + username.charAt(username.length() - 1);
    }
}
