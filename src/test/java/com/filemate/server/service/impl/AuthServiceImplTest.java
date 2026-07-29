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
import com.filemate.server.service.IJwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private FmUserMapper userMapper;
    @Mock
    private FmGuestIdentityMapper guestMapper;
    @Mock
    private FmRefreshTokenMapper refreshTokenMapper;
    @Mock
    private IJwtService jwtService;
    @Mock
    private IAuthAuditService authAuditService;
    @Mock
    private PasswordEncoder passwordEncoder;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                userMapper,
                guestMapper,
                refreshTokenMapper,
                jwtService,
                authAuditService,
                passwordEncoder
        );
        ReflectionTestUtils.setField(authService, "guestIdPepper", "test-guest-pepper");
        lenient().when(jwtService.getAccessTokenTtlSeconds()).thenReturn(7200L);
        lenient().when(jwtService.getRefreshTokenTtlSeconds()).thenReturn(2592000L);
    }

    @Test
    void loginReturnsTokensAndWritesSuccessAudit() {
        FmUser user = activeUser();
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("correct-password", user.getPasswordHash())).thenReturn(true);
        when(jwtService.generateAccessToken(anyString(), eq("ACCOUNT"), anyList()))
                .thenReturn("access-token");
        when(jwtService.generateRefreshToken()).thenReturn("refresh-token");

        AuthResultDTO result = authService.login(
                "admin", "correct-password", "installation-1", "Pixel");

        assertEquals("access-token", result.getAccessToken());
        assertEquals("refresh-token", result.getRefreshToken());
        assertEquals("ACCOUNT", result.getPrincipalType());
        assertTrue(result.isServerAiKey());
        assertEquals(0, user.getFailedLoginCount());
        assertNotNull(user.getLastLoginAt());
        verify(authAuditService).record(
                user.getId(), "admin", AuthAuditEvent.LOGIN_SUCCESS, null);
        verify(refreshTokenMapper).insert(any(FmRefreshToken.class));
    }

    @Test
    void fiveWrongPasswordsPersistLockStateAndAudit() {
        FmUser user = activeUser();
        when(userMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches(eq("wrong-password"), anyString())).thenReturn(false);

        for (int attempt = 1; attempt <= 5; attempt++) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> authService.login(
                            "admin", "wrong-password", "installation-1", "Pixel"));
            assertEquals(ApiErrorCode.LOGIN_FAILED, error.getErrorCode());
        }

        assertEquals(5, user.getFailedLoginCount());
        assertEquals("LOCKED", user.getStatus());
        assertNotNull(user.getLockedUntil());
        assertTrue(user.getLockedUntil().isAfter(Instant.now()));
        verify(userMapper, times(5)).updateById(user);
        verify(authAuditService, times(4)).record(
                user.getId(), "admin", AuthAuditEvent.LOGIN_FAILED, "BAD_CREDENTIALS");
        verify(authAuditService).record(
                user.getId(), "admin", AuthAuditEvent.LOGIN_FAILED, "ACCOUNT_LOCKED");
    }

    @Test
    void lockedAccountIsRejectedWithoutPasswordCheck() {
        FmUser user = activeUser();
        user.setStatus("LOCKED");
        user.setLockedUntil(Instant.now().plusSeconds(300));
        when(userMapper.selectOne(any())).thenReturn(user);

        BusinessException error = assertThrows(BusinessException.class,
                () -> authService.login(
                        "admin", "any-password", "installation-1", "Pixel"));

        assertEquals(ApiErrorCode.ACCOUNT_LOCKED, error.getErrorCode());
        verifyNoInteractions(passwordEncoder);
        verify(authAuditService).record(
                user.getId(), "admin", AuthAuditEvent.LOGIN_FAILED, "ACCOUNT_LOCKED");
    }

    @Test
    void refreshRotatesTokenAndRevokesOldToken() {
        FmUser user = activeUser();
        FmRefreshToken stored = refreshToken(1L, "family-1");
        when(refreshTokenMapper.findActiveByHash(anyString())).thenReturn(stored);
        when(userMapper.selectById(1L)).thenReturn(user);
        when(jwtService.generateRefreshToken()).thenReturn("new-refresh-token");
        when(jwtService.generateAccessToken(anyString(), eq("ACCOUNT"), anyList()))
                .thenReturn("new-access-token");

        AuthResultDTO result = authService.refresh("old-refresh-token");

        assertEquals("new-refresh-token", result.getRefreshToken());
        assertEquals("new-access-token", result.getAccessToken());
        assertNotNull(stored.getRevokedAt());
        assertEquals("ROTATED", stored.getRevokeReason());
        assertEquals(sha256("new-refresh-token"), stored.getReplacedByTokenHash());

        ArgumentCaptor<FmRefreshToken> newTokenCaptor =
                ArgumentCaptor.forClass(FmRefreshToken.class);
        verify(refreshTokenMapper).insert(newTokenCaptor.capture());
        FmRefreshToken newToken = newTokenCaptor.getValue();
        assertEquals("family-1", newToken.getTokenFamilyId());
        assertEquals(sha256("new-refresh-token"), newToken.getTokenHash());
        verify(authAuditService).record(1L, null, AuthAuditEvent.REFRESH, null);
    }

    @Test
    void refreshReplayRevokesRemainingTokenFamily() {
        FmRefreshToken replayed = refreshToken(1L, "family-1");
        replayed.setRevokedAt(Instant.now().minusSeconds(30));
        FmRefreshToken activeFamilyToken = refreshToken(1L, "family-1");

        when(refreshTokenMapper.findActiveByHash(anyString())).thenReturn(null);
        when(refreshTokenMapper.selectOne(any())).thenReturn(replayed);
        when(refreshTokenMapper.selectList(any())).thenReturn(java.util.List.of(activeFamilyToken));

        BusinessException error = assertThrows(BusinessException.class,
                () -> authService.refresh("replayed-refresh-token"));

        assertEquals(ApiErrorCode.REFRESH_TOKEN_REPLAY, error.getErrorCode());
        assertNotNull(activeFamilyToken.getRevokedAt());
        assertEquals("REPLAY", activeFamilyToken.getRevokeReason());
        verify(refreshTokenMapper).updateById(activeFamilyToken);
        verify(authAuditService).record(
                1L, null, AuthAuditEvent.REFRESH_REPLAY, "TOKEN_REPLAY");
    }

    @Test
    void logoutRevokesRefreshTokenAndWritesAudit() {
        FmRefreshToken stored = refreshToken(1L, "family-1");
        when(refreshTokenMapper.selectOne(any())).thenReturn(stored);

        authService.logout("refresh-token");

        assertNotNull(stored.getRevokedAt());
        assertEquals("LOGOUT", stored.getRevokeReason());
        verify(refreshTokenMapper).updateById(stored);
        verify(authAuditService).record(1L, null, AuthAuditEvent.LOGOUT, null);
    }

    @Test
    void guestSessionDoesNotExposeServerAiKey() {
        when(guestMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            FmGuestIdentity guest = invocation.getArgument(0);
            guest.setId(99L);
            return 1;
        }).when(guestMapper).insert((FmGuestIdentity) any(FmGuestIdentity.class));
        when(jwtService.generateAccessToken(anyString(), eq("GUEST"), anyList()))
                .thenReturn("guest-access-token");
        when(jwtService.generateRefreshToken()).thenReturn("guest-refresh-token");

        AuthResultDTO result = authService.createGuestSession("installation-1", "Pixel");

        assertEquals("GUEST", result.getPrincipalType());
        assertFalse(result.isServerAiKey());
        verify(refreshTokenMapper).insert((FmRefreshToken) argThat((FmRefreshToken token) ->
                token.getGuestId().equals(99L) && token.getUserId() == null));
    }

    private static FmUser activeUser() {
        FmUser user = new FmUser();
        user.setId(1L);
        user.setUsername("admin");
        user.setPasswordHash("bcrypt-hash");
        user.setDisplayName("Administrator");
        user.setStatus("ACTIVE");
        user.setFailedLoginCount(0);
        return user;
    }

    private static FmRefreshToken refreshToken(Long userId, String familyId) {
        FmRefreshToken token = new FmRefreshToken();
        token.setId(10L);
        token.setUserId(userId);
        token.setTokenHash("stored-token-hash");
        token.setTokenFamilyId(familyId);
        token.setDeviceName("Pixel");
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        return token;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(
                    digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
