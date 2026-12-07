package com.safewalk.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.Set;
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
     * 비용이 큰 경로 탐색과 쓰기(신고 등록)만 IP별로 빡빡하게 제한한다.
     * 지도 조회(안전·기후 레이어, 공개 신고 목록 GET)는 화면 이동마다 불리므로 넉넉한 한도 하나를 같이 쓴다.
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (!rateLimit.enabled()) {
            return;
        }
        Clock clock = Clock.systemUTC();
        registry.addInterceptor(new RateLimitInterceptor("경로 탐색", rateLimit.routePerMinute(), 60_000, clock))
                .addPathPatterns("/api/route");
        registry.addInterceptor(new RateLimitInterceptor("신고", rateLimit.reportPerMinute(), 60_000, clock,
                        Set.of("POST")))
                .addPathPatterns("/api/reports");
        registry.addInterceptor(new RateLimitInterceptor("지도 조회", rateLimit.mapPerMinute(), 60_000, clock,
                        Set.of("GET", "HEAD")))
                .addPathPatterns("/api/safety/**", "/api/climate/**", "/api/reports");
        // 헬스체크(/api/health/**)는 플랫폼 프로브가 자주 부르므로 제한하지 않는다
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
