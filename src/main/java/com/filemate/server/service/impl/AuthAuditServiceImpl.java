package com.filemate.server.service.impl;

import com.filemate.server.domain.po.FmAuthAudit;
import com.filemate.server.enums.AuthAuditEvent;
import com.filemate.server.mapper.FmAuthAuditMapper;
import com.filemate.server.service.IAuthAuditService;
import com.filemate.server.utils.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthAuditServiceImpl implements IAuthAuditService {

    private final FmAuthAuditMapper authAuditMapper;

    @Value("${filemate.auth-audit-pepper:}")
    private String auditPepper;

    @Override
    public void record(Long userId, String username, AuthAuditEvent event, String failureCode) {
        FmAuthAudit audit = new FmAuthAudit();
        audit.setRequestId(normalizeRequestId(RequestContext.getRequestId()));
        audit.setUserId(userId);
        audit.setUsernameMasked(maskUsername(username));
        audit.setEventType(event.name());
        audit.setFailureCode(failureCode);
        audit.setIpHash(hashNullable(RequestContext.getClientIp(), auditPepper));
        audit.setUserAgentHash(hashNullable(RequestContext.getUserAgent(), ""));
        audit.setCreatedAt(Instant.now());
        authAuditMapper.insert(audit);
    }

    private static String normalizeRequestId(String requestId) {
        if (requestId == null || requestId.isBlank() || requestId.length() > 36) {
            return UUID.randomUUID().toString();
        }
        return requestId;
    }

    private static String maskUsername(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        if (username.length() <= 2) {
            return "***";
        }
        return username.charAt(0) + "***" + username.charAt(username.length() - 1);
    }

    private static String hashNullable(String value, String pepper) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest((value + pepper).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to hash authentication audit metadata", e);
        }
    }
}
