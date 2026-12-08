package com.safewalk.moderation;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ModerationProperties.class)
public class ModerationConfig {

    /** 꺼져 있으면 Noop. 이때는 HTTP 클라이언트도 만들지 않는다 */
    @Bean
    public ReportModerator reportModerator(ModerationProperties properties) {
        if (!properties.enabled()) {
            return new NoopReportModerator();
        }
        return new OllamaReportModerator(properties.baseUrl(), properties.model(), properties.timeout());
    }
}
