package com.safewalk.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 클라이언트 IP별 고정 창(fixed window) 요청 제한. 단일 인스턴스 기준의 남용 방지용이다.
 * 여러 인스턴스로 늘리면 게이트웨이(또는 Redis 등 공유 저장소) 기반 제한으로 옮겨야 한다.
 *
 * 클라이언트 IP는 {@link HttpServletRequest#getRemoteAddr()}만 쓴다. 리버스 프록시 뒤라면
 * server.forward-headers-strategy=native 로 신뢰할 프록시가 넣은 X-Forwarded-For만 반영되게 한다
 * (헤더를 직접 읽으면 누구나 IP를 바꿔 제한을 피할 수 있다).
 */
public class RateLimitInterceptor implements HandlerInterceptor {

    private final String name;
    private final int limit;
    private final long windowMillis;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    private record Window(long startMillis, AtomicInteger count) {
    }

    public RateLimitInterceptor(String name, int limit, long windowMillis, Clock clock) {
        this.name = name;
        this.limit = limit;
        this.windowMillis = windowMillis;
        this.clock = clock;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equals(request.getMethod())) {
            return true;
        }
        long now = clock.millis();
        if (windows.size() > 10_000) {
            windows.values().removeIf(w -> now - w.startMillis() >= windowMillis);
        }
        Window window = windows.compute(request.getRemoteAddr(), (ip, w) ->
                w == null || now - w.startMillis() >= windowMillis ? new Window(now, new AtomicInteger()) : w);
        if (window.count().incrementAndGet() > limit) {
            long retryAfterSec = Math.max(1, (window.startMillis() + windowMillis - now + 999) / 1000);
            response.setHeader("Retry-After", String.valueOf(retryAfterSec));
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    name + " 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.");
        }
        return true;
    }
}
