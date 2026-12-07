package com.safewalk.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** IP별 분당 요청 한도. 테스트에서는 enabled=false로 끈다(src/test/resources/config/application.properties). */
@ConfigurationProperties(prefix = "safewalk.rate-limit")
public record RateLimitProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("60") int routePerMinute,
        @DefaultValue("5") int reportPerMinute,
        @DefaultValue("300") int mapPerMinute) {
}
