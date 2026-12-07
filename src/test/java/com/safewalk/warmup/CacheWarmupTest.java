package com.safewalk.warmup;

import com.safewalk.climate.ClimateLayerQueryService;
import com.safewalk.config.ApiException;
import com.safewalk.config.ErrorCode;
import com.safewalk.route.RouteService;
import com.safewalk.safety.SafetyLayerQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.dao.QueryTimeoutException;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CacheWarmupTest {

    private final RouteService routeService = mock(RouteService.class);
    private final ClimateLayerQueryService climate = mock(ClimateLayerQueryService.class);
    private final SafetyLayerQueryService safety = mock(SafetyLayerQueryService.class);

    @Test
    void disabledDoesNothingOnReady() {
        Executor executor = mock(Executor.class);
        new CacheWarmup(routeService, climate, safety, false, executor).onApplicationReady();

        verifyNoInteractions(executor, routeService, climate, safety);
    }

    @Test
    void enabledHandsWorkToExecutorInsteadOfRunningOnCaller() {
        List<Runnable> submitted = new ArrayList<>();
        new CacheWarmup(routeService, climate, safety, true, submitted::add).onApplicationReady();

        assertThat(submitted).hasSize(1);
        verifyNoInteractions(routeService, climate, safety);
    }

    @Test
    void runComputesEveryPairInEveryModeAndTouchesLayers() {
        new CacheWarmup(routeService, climate, safety, true, Runnable::run).onApplicationReady();

        for (CacheWarmup.Pair p : CacheWarmup.ROUTE_PAIRS) {
            for (String mode : List.of("SHORTEST", "SAFE", "RAIN")) {
                verify(routeService).findRoute(p.startLat(), p.startLng(), p.endLat(), p.endLng(), mode);
            }
        }
        verify(routeService, times(CacheWarmup.ROUTE_PAIRS.size() * 3))
                .findRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyString());
        verify(climate).getShelters(anyDouble(), anyDouble(), anyDouble(), anyDouble());
        verify(climate).getFloodZones(anyDouble(), anyDouble(), anyDouble(), anyDouble());
        verify(safety).getLayers(anyDouble(), anyDouble(), anyDouble(), anyDouble(), anySet());
    }

    @Test
    void routeAndLayerFailuresAreSwallowedAndRemainingRoutesStillRun() {
        when(routeService.findRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble(), eq("SHORTEST")))
                .thenThrow(new QueryTimeoutException("canceling statement due to statement timeout"));
        when(routeService.findRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble(), eq("RAIN")))
                .thenThrow(new ApiException(ErrorCode.ROUTE_NOT_FOUND, "경로 없음"));
        when(climate.getShelters(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenThrow(new IllegalStateException("db down"));

        CacheWarmup warmup = new CacheWarmup(routeService, climate, safety, true, Runnable::run);
        assertThatCode(warmup::onApplicationReady).doesNotThrowAnyException();

        verify(routeService, times(CacheWarmup.ROUTE_PAIRS.size() * 3))
                .findRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyString());
    }

    @Test
    void executorRejectionDoesNotPropagate() {
        Executor rejecting = task -> {
            throw new IllegalStateException("rejected");
        };
        CacheWarmup warmup = new CacheWarmup(routeService, climate, safety, true, rejecting);

        assertThatCode(warmup::onApplicationReady).doesNotThrowAnyException();
        verifyNoInteractions(routeService);
    }

    @Test
    void representativePairsAreLongButWithinRouteLimit() {
        for (CacheWarmup.Pair p : CacheWarmup.ROUTE_PAIRS) {
            double m = haversineMeters(p.startLat(), p.startLng(), p.endLat(), p.endLng());
            assertThat(m).as(p.name()).isBetween(14_000.0, 20_000.0);
        }
    }

    private static double haversineMeters(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * 6_371_000 * Math.asin(Math.sqrt(a));
    }

    @Test
    void testConfigDisablesWarmup() throws Exception {
        Properties props = PropertiesLoaderUtils.loadProperties(new ClassPathResource("config/application.properties"));
        assertThat(props.getProperty("safewalk.warmup.enabled")).isEqualTo("false");
    }
}
