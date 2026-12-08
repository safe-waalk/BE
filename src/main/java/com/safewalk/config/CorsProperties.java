package com.safewalk.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 브라우저에서 BE를 직접 호출할 수 있는 출처(origin) 목록.
 * 비어 있으면 CORS를 열지 않는다(같은 도메인 서빙 또는 dev proxy 전제).
 */
@ConfigurationProperties(prefix = "safewalk.cors")
public record CorsProperties(List<String> allowedOrigins) {

    public CorsProperties {
        allowedOrigins = allowedOrigins == null
                ? List.of()
                : allowedOrigins.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
