package com.safewalk.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * JSON API 응답에 붙이는 기본 보안 헤더. 브라우저가 응답을 HTML로 해석하거나 프레임에 넣지 못하게 한다.
 * Cache-Control은 응답마다 다르므로 {@link CacheControlAdvice} 한 곳에서 정한다. 여기서는 아무도 정하지 않은 응답에만 no-store를 채운다.
 */
@Component
public class SecurityHeadersFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
        chain.doFilter(request, response);
        // 본문 없는 응답처럼 CacheControlAdvice를 거치지 않은 응답은 저장하지 않게 한다(이미 정해졌으면 건드리지 않음)
        if (!response.isCommitted() && !response.containsHeader("Cache-Control")) {
            response.setHeader("Cache-Control", CacheControlAdvice.NO_STORE);
        }
    }
}
