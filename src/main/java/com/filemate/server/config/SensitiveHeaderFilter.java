package com.filemate.server.config;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Set;

/**
 * 敏感请求头日志保护。
 * 仅记录请求头是否存在，不读取到日志、更不替换原始值，保证访客 Key
 * 能传递给 Controller，同时避免在应用日志中泄漏。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class SensitiveHeaderFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(SensitiveHeaderFilter.class);

    private static final Set<String> REDACTION_LOG_HEADERS = Set.of(
            "x-deepseek-api-key"
    );

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var httpRequest = (HttpServletRequest) request;

        // 只记录是否存在。不能包装并替换请求头，否则 Controller 无法取得访客 API Key。
        for (String header : REDACTION_LOG_HEADERS) {
            String value = httpRequest.getHeader(header);
            if (value != null && !value.isBlank()) {
                log.debug("Header {} present (redacted)", header);
            }
        }

        chain.doFilter(request, response);
    }
}
