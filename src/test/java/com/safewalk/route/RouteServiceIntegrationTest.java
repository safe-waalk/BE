package com.safewalk.route;

import com.safewalk.LocalDbIntegrationTest;
import com.safewalk.route.dto.RouteResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

@LocalDbIntegrationTest
class RouteServiceIntegrationTest {

    @Autowired
    private RouteService routeService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** 서울 전체 DB에만 있는 데이터를 쓰는 테스트는 도심 일부 픽스처(CI)에서는 건너뛴다. */
    private void assumeVertexInSmallComponent(long vertexId) {
        Integer n = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM ways_vertices_pgr
                WHERE id = ? AND component IS NOT NULL AND component <> 1
                """, Integer.class, vertexId);
        assumeThat(n).as("꼭짓점 %d이 작은 연결 요소로 적재돼 있어야 한다", vertexId).isEqualTo(1);
    }

    private void assumeEdge(long gid) {
        Integer n = jdbcTemplate.queryForObject("SELECT count(*) FROM ways WHERE gid = ?", Integer.class, gid);
        assumeThat(n).as("간선 %d이 적재돼 있어야 한다", gid).isEqualTo(1);
    }

    // 서울시청 근처 두 좌표 (verify-walk-network.sql과 동일)
    private static final double START_LAT = 37.5665;
    private static final double START_LNG = 126.9780;
    private static final double END_LAT   = 37.5600;
    private static final double END_LNG   = 126.9700;

    @Test
    void safeRouteScoreIsGreaterThanOrEqualToShortestRouteScore() {
        RouteResponse safe     = routeService.findRoute(START_LAT, START_LNG, END_LAT, END_LNG, "SAFE");
        RouteResponse shortest = routeService.findRoute(START_LAT, START_LNG, END_LAT, END_LNG, "SHORTEST");

        assertThat(safe.estimatedSafetyScore())
                .isGreaterThanOrEqualTo(shortest.estimatedSafetyScore());
    }

    @Test
    void shortestRouteDistanceIsLessThanOrEqualToSafeRouteDistance() {
        RouteResponse safe     = routeService.findRoute(START_LAT, START_LNG, END_LAT, END_LNG, "SAFE");
        RouteResponse shortest = routeService.findRoute(START_LAT, START_LNG, END_LAT, END_LNG, "SHORTEST");

        assertThat(shortest.totalDistanceMeters())
                .isLessThanOrEqualTo(safe.totalDistanceMeters());
    }

    @Test
    void coordinatesOutsideSeoulReturns404() {
        // 제주도 좌표 — 서울 도보망에서 1km 초과 거리
        assertThatThrownBy(() ->
                routeService.findRoute(33.4996, 126.5312, 33.4900, 126.5200, "SAFE"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void mainComponentIsTheLargestOne() {
        Integer filled = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM ways_vertices_pgr WHERE component IS NOT NULL", Integer.class);
        assumeThat(filled).as("component가 채워진 DB에서만").isPositive();
        Long largest = jdbcTemplate.queryForObject("""
                SELECT component FROM ways_vertices_pgr WHERE component IS NOT NULL
                GROUP BY component ORDER BY count(*) DESC, component LIMIT 1
                """, Long.class);
        assertThat(routeService.mainComponent()).contains(largest);
    }

    @Test
    void pointNextToSmallIslandSnapsToMainNetwork() {
        assumeVertexInSmallComponent(238449);
        // 꼭짓점 238449는 작은 연결 요소(본 연결망에서 약 375m). 예전에는 여기에 스냅돼 경로를 못 찾았다
        RouteResponse route = routeService.findRoute(37.4480163, 127.015563, 37.4530, 127.0200, "SHORTEST");
        assertThat(route.coordinates()).isNotEmpty();
    }

    @Test
    void pointFartherThan500mFromMainNetworkReturns404() {
        assumeVertexInSmallComponent(262667);
        // 꼭짓점 262667은 작은 연결 요소이고 본 연결망 간선까지 약 700m
        assertThatThrownBy(() ->
                routeService.findRoute(37.4192609, 126.8252616, 37.4250, 126.8300, "SAFE"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    // 간선 133303(보행로, 약 566m) 위 fraction 0.3과 0.565 지점 — 약 150m 떨어짐
    private static final double SAME_EDGE_LAT1 = 37.57725878708198;
    private static final double SAME_EDGE_LNG1 = 126.97497970712908;
    private static final double SAME_EDGE_LAT2 = 37.57636070069779;
    private static final double SAME_EDGE_LNG2 = 126.97447932744669;

    @Test
    void twoPointsOnTheSameEdgeReturnTheEdgePart() {
        assumeEdge(133303);
        RouteResponse route = routeService.findRoute(SAME_EDGE_LAT1, SAME_EDGE_LNG1, SAME_EDGE_LAT2, SAME_EDGE_LNG2, "SHORTEST");

        assertThat(route.totalDistanceMeters()).isBetween(140.0, 160.0);
        assertThat(route.coordinates().get(0).lat()).isCloseTo(SAME_EDGE_LAT1, org.assertj.core.api.Assertions.within(1e-6));
        assertThat(route.coordinates().get(route.coordinates().size() - 1).lng())
                .isCloseTo(SAME_EDGE_LNG2, org.assertj.core.api.Assertions.within(1e-6));
    }

    @Test
    void routeStartsAndEndsAtSnappedPointsNotVertices() {
        // 시청 앞 좌표는 간선 중간에 스냅된다. 응답 첫 점은 입력 좌표에서 스냅 거리(수십 m) 안이어야 한다
        RouteResponse route = routeService.findRoute(START_LAT, START_LNG, END_LAT, END_LNG, "SAFE");
        var first = route.coordinates().get(0);
        var last = route.coordinates().get(route.coordinates().size() - 1);
        assertThat(SearchEnvelope.distanceMeters(START_LAT, START_LNG, first.lat(), first.lng())).isLessThan(60.0);
        assertThat(SearchEnvelope.distanceMeters(END_LAT, END_LNG, last.lat(), last.lng())).isLessThan(60.0);
        // 총거리는 잘린 첫·끝 간선 길이를 포함해 선형 길이와 맞는다
        double polyline = 0;
        for (int i = 1; i < route.coordinates().size(); i++) {
            var a = route.coordinates().get(i - 1);
            var b = route.coordinates().get(i);
            polyline += SearchEnvelope.distanceMeters(a.lat(), a.lng(), b.lat(), b.lng());
        }
        assertThat(route.totalDistanceMeters()).isCloseTo(polyline, org.assertj.core.api.Assertions.within(polyline * 0.02));
    }

    @Test
    void inputsCloserThan20mAreTooClose() {
        assertThatThrownBy(() ->
                routeService.findRoute(SAME_EDGE_LAT1, SAME_EDGE_LNG1, SAME_EDGE_LAT1 + 0.0001, SAME_EDGE_LNG1, "SAFE"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
