package com.filemate.server.config;

import com.filemate.server.utils.RequestContext;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.UUID;

/**
 * RequestId 过滤器。
 * 客户端可通过 X-Request-Id Header 传入自定义 ID，未传则自动生成 UUID。
 * RequestId 写入 ThreadLocal 和 MDC，后续日志可自动携带。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter implements Filter {

    private static final String HEADER_REQUEST_ID = "X-Request-Id";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var httpRequest = (HttpServletRequest) request;
        String requestId = httpRequest.getHeader(HEADER_REQUEST_ID);
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }

        RequestContext.setRequestId(requestId);
        RequestContext.setClientIp(httpRequest.getRemoteAddr());
        RequestContext.setUserAgent(httpRequest.getHeader("User-Agent"));
        MDC.put("requestId", requestId);

        try {
            chain.doFilter(request, response);
        } finally {
            RequestContext.clear();
            MDC.remove("requestId");
        }
    }
}
