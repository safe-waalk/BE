package com.safewalk.warmup;

import com.safewalk.climate.ClimateLayerQueryService;
import com.safewalk.route.RouteService;
import com.safewalk.safety.SafetyLayerQueryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * 기동 직후 DB 버퍼 캐시를 데운다.
 *
 * <p>오래 쉬었던 DB(Supabase 무료 플랜 등)에서는 첫 장거리 경로가 디스크에서 그래프를 읽느라 3~5초 걸려
 * 경로 쿼리 상한(safewalk.route.statement-timeout, 기본 5초)에 걸릴 수 있다. 앱이 준비되면(ApplicationReadyEvent)
 * 별도 스레드에서 서울 동서·남북 장거리 경로 몇 개와 작은 범위의 레이어 조회를 한 번씩 돌려 둔다.
 *
 * <p>기동·readiness를 막지 않고, 실패해도 WARN 한 줄만 남기고 넘어간다. 인스턴스가 뜰 때마다 한 번만 돈다.
 */
@Component
public class CacheWarmup {

    private static final Logger log = LoggerFactory.getLogger(CacheWarmup.class);

    /** 직선 15~20km 안팎의 서울 장거리 쌍(동서·남북·대각선) */
    static final List<Pair> ROUTE_PAIRS = List.of(
            new Pair("화곡-강남", 37.5415, 126.8402, 37.4979, 127.0276),
            new Pair("수유-사당", 37.6380, 127.0257, 37.4765, 126.9816),
            new Pair("마포-잠실", 37.5663, 126.9019, 37.5133, 127.1001));

    static final List<String> MODES = List.of("SHORTEST", "SAFE", "RAIN");

    // 시청 근처 약 450m x 450m. 레이어 쿼리의 계획·인덱스만 데우는 용도라 작게 잡는다
    private static final double SW_LAT = 37.5645, SW_LNG = 126.9755, NE_LAT = 37.5685, NE_LNG = 126.9805;
    private static final Set<String> SAFETY_LAYERS = Set.of("cctv", "securityLight", "safetyBell", "crimeZone");

    private final RouteService routeService;
    private final ClimateLayerQueryService climateLayerQueryService;
    private final SafetyLayerQueryService safetyLayerQueryService;
    private final boolean enabled;
    private final Executor executor;

    @Autowired
    public CacheWarmup(RouteService routeService,
                       ClimateLayerQueryService climateLayerQueryService,
                       SafetyLayerQueryService safetyLayerQueryService,
                       @Value("${safewalk.warmup.enabled:true}") boolean enabled) {
        this(routeService, climateLayerQueryService, safetyLayerQueryService, enabled, CacheWarmup::startDaemonThread);
    }

    CacheWarmup(RouteService routeService,
                ClimateLayerQueryService climateLayerQueryService,
                SafetyLayerQueryService safetyLayerQueryService,
                boolean enabled,
                Executor executor) {
        this.routeService = routeService;
        this.climateLayerQueryService = climateLayerQueryService;
        this.safetyLayerQueryService = safetyLayerQueryService;
        this.enabled = enabled;
        this.executor = executor;
    }

    /** 한 번만 쓰는 데몬 스레드. 종료를 막지 않는다 */
    private static void startDaemonThread(Runnable task) {
        Thread thread = new Thread(task, "cache-warmup");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!enabled) {
            log.info("DB 캐시 워밍업 꺼짐 (safewalk.warmup.enabled=false)");
            return;
        }
        try {
            executor.execute(this::run);
        } catch (RuntimeException e) {
            log.warn("DB 캐시 워밍업을 시작하지 못함: {}", describe(e));
        }
    }

    /** 경로·레이어 조회를 차례로 한 번씩 돌린다. 어떤 예외도 밖으로 내보내지 않는다 */
    void run() {
        long startedAt = System.nanoTime();
        int ok = 0;
        int failed = 0;
        log.info("DB 캐시 워밍업 시작: 경로 {}건, 레이어 조회", ROUTE_PAIRS.size() * MODES.size());
        for (Pair pair : ROUTE_PAIRS) {
            for (String mode : MODES) {
                long t = System.nanoTime();
                try {
                    var route = routeService.findRoute(pair.startLat(), pair.startLng(), pair.endLat(), pair.endLng(), mode);
                    ok++;
                    log.info("워밍업 경로 {} {}: {}ms{}", pair.name(), mode, elapsedMs(t),
                            route == null ? "" : " (" + Math.round(route.totalDistanceMeters()) + "m)");
                } catch (Exception e) {
                    failed++;
                    log.warn("워밍업 경로 {} {} 실패 ({}ms): {}", pair.name(), mode, elapsedMs(t), describe(e));
                }
            }
        }
        long t = System.nanoTime();
        try {
            climateLayerQueryService.getShelters(SW_LAT, SW_LNG, NE_LAT, NE_LNG);
            climateLayerQueryService.getFloodZones(SW_LAT, SW_LNG, NE_LAT, NE_LNG);
            safetyLayerQueryService.getLayers(SW_LAT, SW_LNG, NE_LAT, NE_LNG, SAFETY_LAYERS);
            ok++;
            log.info("워밍업 레이어 조회: {}ms", elapsedMs(t));
        } catch (Exception e) {
            failed++;
            log.warn("워밍업 레이어 조회 실패 ({}ms): {}", elapsedMs(t), describe(e));
        }
        log.info("DB 캐시 워밍업 끝: 성공 {}건, 실패 {}건, 총 {}ms", ok, failed, elapsedMs(startedAt));
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /** 스택 트레이스 없이 예외 종류와 메시지만 */
    private static String describe(Throwable e) {
        return e.getClass().getSimpleName() + ": " + e.getMessage();
    }

    record Pair(String name, double startLat, double startLng, double endLat, double endLng) {}
}
