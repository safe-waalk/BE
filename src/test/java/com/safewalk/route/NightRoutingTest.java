package com.safewalk.route;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class NightRoutingTest {

    private static final SearchEnvelope ENV = new SearchEnvelope(37.5, 126.9, 37.6, 127.1);

    @Test
    void nightIsFrom20To6Seoul() {
        assertThat(RouteService.isNight(LocalTime.of(19, 59))).isFalse();
        assertThat(RouteService.isNight(LocalTime.of(20, 0))).isTrue();
        assertThat(RouteService.isNight(LocalTime.of(2, 30))).isTrue();
        assertThat(RouteService.isNight(LocalTime.of(5, 59))).isTrue();
        assertThat(RouteService.isNight(LocalTime.of(6, 0))).isFalse();
        assertThat(RouteService.isNight(LocalTime.of(13, 0))).isFalse();
    }

    @Test
    void heatAvoidsPedestrianUnderpassOnlyAtNight() {
        assertThat(RouteMode.HEAT.edgesSql(ENV, true)).contains("underpass = 'PEDESTRIAN'");
        assertThat(RouteMode.HEAT.edgesSql(ENV, false)).doesNotContain("underpass");
    }

    @Test
    void edgesSqlIsEscapedForTheDijkstraStringLiteral() {
        String body = RouteService.sqlLiteralBody(RouteMode.HEAT.edgesSql(ENV, true));
        assertThat(body).contains("''PEDESTRIAN''").doesNotContain(" 'PEDESTRIAN'");
    }

    @Test
    void safeAvoidsAllUnderpassesOnlyAtNight() {
        assertThat(RouteMode.SAFE.edgesSql(ENV, true)).contains("underpass IN ('PEDESTRIAN', 'ROAD')");
        assertThat(RouteMode.SAFE.edgesSql(ENV, false)).doesNotContain("underpass");
        String body = RouteService.sqlLiteralBody(RouteMode.SAFE.edgesSql(ENV, true));
        assertThat(body).contains("''PEDESTRIAN'', ''ROAD''");
    }

    @Test
    void safeAvoidsFloodZonesOnlyDuringRainAlert() {
        assertThat(RouteMode.SAFE.edgesSql(ENV, false, true)).contains("CASE WHEN in_flood_zone THEN 8 ELSE 1 END");
        assertThat(RouteMode.SAFE.edgesSql(ENV, false, false)).doesNotContain("in_flood_zone");
        // 밤 + 호우 경보면 두 배수가 모두 붙는다
        assertThat(RouteMode.SAFE.edgesSql(ENV, true, true)).contains("underpass IN").contains("in_flood_zone");
        for (RouteMode mode : new RouteMode[]{RouteMode.SHORTEST, RouteMode.HEAT, RouteMode.RAIN}) {
            assertThat(mode.edgesSql(ENV, false, true)).isEqualTo(mode.edgesSql(ENV, false, false));
        }
    }

    @Test
    void otherModesIgnoreNight() {
        for (RouteMode mode : new RouteMode[]{RouteMode.SHORTEST, RouteMode.RAIN}) {
            assertThat(mode.edgesSql(ENV, true)).isEqualTo(mode.edgesSql(ENV, false));
        }
    }
}
