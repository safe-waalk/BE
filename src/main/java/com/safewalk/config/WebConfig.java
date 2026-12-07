package com.safewalk.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableConfigurationProperties({CorsProperties.class, RateLimitProperties.class})
public class WebConfig implements WebMvcConfigurer {

    private final CorsProperties corsProperties;
    private final RateLimitProperties rateLimit;

    public WebConfig(CorsProperties corsProperties, RateLimitProperties rateLimit) {
        this.corsProperties = corsProperties;
        this.rateLimit = rateLimit;
    }

    /**
     * 비용이 큰 경로 탐색과 쓰기(신고)만 IP별로 제한한다. 지도 레이어 조회는 화면 이동마다 불리므로 넉넉히 둔다.
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (!rateLimit.enabled()) {
            return;
        }
        Clock clock = Clock.systemUTC();
        registry.addInterceptor(new RateLimitInterceptor("경로 탐색", rateLimit.routePerMinute(), 60_000, clock))
                .addPathPatterns("/api/route");
        registry.addInterceptor(new RateLimitInterceptor("신고", rateLimit.reportPerMinute(), 60_000, clock))
                .addPathPatterns("/api/reports");
        registry.addInterceptor(new RateLimitInterceptor("지도 조회", rateLimit.mapPerMinute(), 60_000, clock))
                .addPathPatterns("/api/safety/**", "/api/climate/**", "/api/health/**");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (corsProperties.allowedOrigins().isEmpty()) {
            return;
        }
        registry.addMapping("/api/**")
                .allowedOrigins(corsProperties.allowedOrigins().toArray(String[]::new))
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("Content-Type")
                .maxAge(3600);
    }
}
