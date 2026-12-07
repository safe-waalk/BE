package com.safewalk.route;

import com.safewalk.LocalDbIntegrationTest;
import com.safewalk.config.ApiException;
import com.safewalk.config.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@LocalDbIntegrationTest
class RouteErrorCodeIntegrationTest {

    @Autowired
    private RouteService routeService;

    @Test
    void sameStartAndEndIsTooClose() {
        assertThatThrownBy(() -> routeService.findRoute(37.5665, 126.9780, 37.5665, 126.9780, "SAFE"))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo(ErrorCode.TOO_CLOSE));
    }

    @Test
    void pointFarFromWalkGraphIsRouteNotFound() {
        // 서비스 지역 안이지만 적재 bbox(경도 127.18까지) 밖이라 1km 안에 꼭짓점이 없다
        assertThatThrownBy(() -> routeService.findRoute(37.715, 127.265, 37.70, 127.25, "SAFE"))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo(ErrorCode.ROUTE_NOT_FOUND));
    }
}
