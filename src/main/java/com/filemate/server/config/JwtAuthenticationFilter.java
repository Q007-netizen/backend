package com.filemate.server.config;

import com.filemate.server.service.IJwtService;
import com.nimbusds.jwt.JWTClaimsSet;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

/**
 * JWT 验证过滤器。
 * 从 Authorization Header 中提取 Bearer Token，验证并注入 Spring Security 上下文。
 */
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private final IJwtService jwtService;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                     HttpServletResponse response,
                                     FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");// 获取 Authorization Header

        if (header == null || !header.startsWith("Bearer ")) {// 如果没有 Authorization Header 或者不是 Bearer Token，直接放行
            chain.doFilter(request, response);
            return;
        }

        String token = header.substring(7);//
        JWTClaimsSet claims = jwtService.verifyAndParse(token);

        if (claims == null) {
            chain.doFilter(request, response);
            return;
        }

        try {
            String subject = claims.getSubject();
            String principalType = claims.getStringClaim("principalType");
            List<String> scopes = claims.getStringListClaim("scope");

            List<SimpleGrantedAuthority> authorities = scopes != null
                    ? scopes.stream().map(SimpleGrantedAuthority::new).collect(Collectors.toList())
                    : List.of();

            var auth = new UsernamePasswordAuthenticationToken(subject, null, authorities);
            auth.setDetails(principalType);

            SecurityContextHolder.getContext().setAuthentication(auth);
        } catch (Exception e) {
            log.debug("Failed to extract claims from valid JWT: {}", e.getMessage());
        }

        chain.doFilter(request, response);
    }
}
