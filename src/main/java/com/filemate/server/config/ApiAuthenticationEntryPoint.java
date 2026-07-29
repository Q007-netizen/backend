package com.filemate.server.config;

import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.utils.RequestContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 将 Spring Security 的未认证结果转换为项目统一的 JSON 响应。
 *
 * Android 客户端依赖明确的 401 状态触发 Refresh Token 自动续期，
 * 因此这里不能沿用可能返回 403 的默认 AuthenticationEntryPoint。
 */
@Component
@RequiredArgsConstructor
public class ApiAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException)
            throws IOException, ServletException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        objectMapper.writeValue(
                response.getOutputStream(),
                ApiEnvelope.error(ApiErrorCode.AUTH_REQUIRED, RequestContext.getRequestId())
        );
    }
}
