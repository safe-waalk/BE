package com.safewalk.moderation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 위험 신고 사전 검수(로컬 LLM) 설정. 기본은 꺼짐이며, 꺼져 있으면 외부 호출도 DB 쓰기도 하지 않는다.
 *
 * @param enabled       켜면 신고 저장 뒤 별도 스레드에서 검수해 report_moderation에 기록한다
 * @param baseUrl       Ollama 주소
 * @param model         Ollama 모델 태그
 * @param timeout       LLM 호출 한 번의 응답 상한
 * @param queueCapacity 검수 대기열 크기. 가득 차면 그 신고는 SKIPPED로 남긴다
 */
@ConfigurationProperties(prefix = "safewalk.moderation")
public record ModerationProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("http://localhost:11434") String baseUrl,
        @DefaultValue("qwen3.5:4b") String model,
        @DefaultValue("15s") Duration timeout,
        @DefaultValue("50") int queueCapacity) {
}
