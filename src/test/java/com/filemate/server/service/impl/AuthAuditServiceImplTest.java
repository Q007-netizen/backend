package com.filemate.server.service.impl;

import com.filemate.server.domain.po.FmAuthAudit;
import com.filemate.server.enums.AuthAuditEvent;
import com.filemate.server.mapper.FmAuthAuditMapper;
import com.filemate.server.utils.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuthAuditServiceImplTest {

    @Mock
    private FmAuthAuditMapper authAuditMapper;

    @AfterEach
    void clearRequestContext() {
        RequestContext.clear();
    }

    @Test
    void auditStoresOnlyMaskedAndHashedRequestMetadata() {
        AuthAuditServiceImpl service = new AuthAuditServiceImpl(authAuditMapper);
        ReflectionTestUtils.setField(service, "auditPepper", "audit-pepper");
        RequestContext.setRequestId("3ffab7ad-b171-4b2d-a132-74c3443b7764");
        RequestContext.setClientIp("192.0.2.15");
        RequestContext.setUserAgent("FileMate/0.1 Android");

        service.record(7L, "administrator",
                AuthAuditEvent.LOGIN_FAILED, "BAD_CREDENTIALS");

        ArgumentCaptor<FmAuthAudit> captor = ArgumentCaptor.forClass(FmAuthAudit.class);
        verify(authAuditMapper).insert(captor.capture());
        FmAuthAudit audit = captor.getValue();

        assertEquals("3ffab7ad-b171-4b2d-a132-74c3443b7764", audit.getRequestId());
        assertEquals(7L, audit.getUserId());
        assertEquals("a***r", audit.getUsernameMasked());
        assertEquals("LOGIN_FAILED", audit.getEventType());
        assertEquals("BAD_CREDENTIALS", audit.getFailureCode());
        assertEquals(64, audit.getIpHash().length());
        assertEquals(64, audit.getUserAgentHash().length());
        assertNotEquals("192.0.2.15", audit.getIpHash());
        assertNotEquals("FileMate/0.1 Android", audit.getUserAgentHash());
        assertNotNull(audit.getCreatedAt());
    }

    @Test
    void invalidRequestIdIsReplacedWithServerUuid() {
        AuthAuditServiceImpl service = new AuthAuditServiceImpl(authAuditMapper);
        ReflectionTestUtils.setField(service, "auditPepper", "audit-pepper");
        RequestContext.setRequestId("x".repeat(80));

        service.record(null, "unknown", AuthAuditEvent.LOGIN_FAILED, "BAD_CREDENTIALS");

        ArgumentCaptor<FmAuthAudit> captor = ArgumentCaptor.forClass(FmAuthAudit.class);
        verify(authAuditMapper).insert(captor.capture());
        String requestId = captor.getValue().getRequestId();
        assertEquals(36, requestId.length());
        assertNotEquals("x".repeat(80), requestId);
    }
}
