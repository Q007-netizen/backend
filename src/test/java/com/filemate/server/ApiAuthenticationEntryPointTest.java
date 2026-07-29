package com.filemate.server;

import com.filemate.server.config.ApiAuthenticationEntryPoint;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.utils.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import tools.jackson.databind.ObjectMapper;

import java.io.OutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ApiAuthenticationEntryPointTest {

    @AfterEach
    void clearRequestContext() {
        RequestContext.clear();
    }

    @Test
    void returnsStandardUnauthorizedEnvelopeForExpiredOrMissingAccessToken() throws Exception {
        ObjectMapper objectMapper = mock(ObjectMapper.class);
        ApiAuthenticationEntryPoint entryPoint = new ApiAuthenticationEntryPoint(objectMapper);
        MockHttpServletResponse response = new MockHttpServletResponse();
        RequestContext.setRequestId("request-auth-401");

        entryPoint.commence(
                new MockHttpServletRequest(),
                response,
                new InsufficientAuthenticationException("Access Token expired")
        );

        assertEquals(401, response.getStatus());
        assertEquals("Bearer", response.getHeader(HttpHeaders.WWW_AUTHENTICATE));

        ArgumentCaptor<ApiEnvelope<?>> envelopeCaptor =
                ArgumentCaptor.forClass(ApiEnvelope.class);
        verify(objectMapper).writeValue(any(OutputStream.class), envelopeCaptor.capture());
        ApiEnvelope<?> envelope = envelopeCaptor.getValue();
        assertEquals("AUTH_REQUIRED", envelope.getCode());
        assertEquals("request-auth-401", envelope.getRequestId());
    }
}
