package com.safewalk.route;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class NightRoutingTest {

    private static final SearchEnvelope ENV = new SearchEnvelope(37.5, 126.9, 37.6, 127.1);

    private static final String ROAD_ONLY = "CASE WHEN underpass = 'ROAD' THEN 30 ELSE 1 END";

    private static String sql(RouteMode mode, String factor) {
        String[] cost = switch (mode) {
            case SAFE -> new String[]{"COALESCE(safety_cost, cost)", "COALESCE(safety_cost, cost)"};
            case SHORTEST -> new String[]{"cost", "reverse_cost"};
            case HEAT -> new String[]{"heat_cost", "heat_cost"};
            case RAIN -> new String[]{"rain_cost", "rain_cost"};
        };
        return "SELECT gid AS id, source, target, " + cost[0] + factor + " AS cost, "
                + cost[1] + factor + " AS reverse_cost FROM ways WHERE the_geom && " + ENV.toSql();
    }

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
        // 지하차도 ×30은 heat_cost에 이미 들어 있어 더 붙이지 않는다
        assertThat(RouteMode.HEAT.edgesSql(ENV, true))
                .isEqualTo(sql(RouteMode.HEAT, " * CASE WHEN underpass = 'PEDESTRIAN' THEN 10 ELSE 1 END"));
        assertThat(RouteMode.HEAT.edgesSql(ENV, false)).isEqualTo(sql(RouteMode.HEAT, ""));
    }

    @Test
    void edgesSqlIsEscapedForTheDijkstraStringLiteral() {
        String body = RouteService.sqlLiteralBody(RouteMode.HEAT.edgesSql(ENV, true));
        assertThat(body).contains("''PEDESTRIAN''").doesNotContain(" 'PEDESTRIAN'");
        String safe = RouteService.sqlLiteralBody(RouteMode.SAFE.edgesSql(ENV, true, true));
        assertThat(safe).contains("''ROAD''").contains("''PEDESTRIAN''").doesNotContain(" 'ROAD'");
    }

    @Test
    void roadUnderpassIsTimes30InShortestAndSafeAlways() {
        for (boolean night : new boolean[]{false, true}) {
            for (boolean rain : new boolean[]{false, true}) {
                assertThat(RouteMode.SHORTEST.edgesSql(ENV, night, rain)).isEqualTo(sql(RouteMode.SHORTEST, " * " + ROAD_ONLY));
                assertThat(RouteMode.SAFE.edgesSql(ENV, night, rain)).contains("CASE WHEN underpass = 'ROAD' THEN 30");
            }
        }
    }

    @Test
    void heatAndRainCostsAreNotPenalizedTwiceForRoadUnderpass() {
        for (boolean night : new boolean[]{false, true}) {
            for (boolean rain : new boolean[]{false, true}) {
                assertThat(RouteMode.HEAT.edgesSql(ENV, night, rain)).doesNotContain("'ROAD'");
                assertThat(RouteMode.RAIN.edgesSql(ENV, night, rain)).isEqualTo(sql(RouteMode.RAIN, ""));
            }
        }
    }

    @Test
    void safeByDayWithoutAlertOnlyAvoidsRoadUnderpass() {
        assertThat(RouteMode.SAFE.edgesSql(ENV, false, false)).isEqualTo(sql(RouteMode.SAFE, " * " + ROAD_ONLY));
    }

    @Test
    void safeAtNightWithoutAlertAvoidsPedestrianUnderpassTimes10() {
        assertThat(RouteMode.SAFE.edgesSql(ENV, true, false)).isEqualTo(sql(RouteMode.SAFE,
                " * CASE WHEN underpass = 'ROAD' THEN 30 WHEN underpass = 'PEDESTRIAN' THEN 10 ELSE 1 END"));
    }

    @Test
    void safeDuringRainAlertByDayAvoidsUnderpassesTimes30AndFloodZonesTimes8() {
        assertThat(RouteMode.SAFE.edgesSql(ENV, false, true)).isEqualTo(sql(RouteMode.SAFE,
                " * CASE WHEN underpass = 'ROAD' THEN 30 WHEN underpass = 'PEDESTRIAN' THEN 30 ELSE 1 END"
                        + " * CASE WHEN in_flood_zone THEN 8 ELSE 1 END"));
    }

    @Test
    void safeDuringRainAlertAtNightUsesOnlyTheLargerUnderpassFactor() {
        String sql = RouteMode.SAFE.edgesSql(ENV, true, true);
        // 보행자 지하보도는 ×30 하나만 — 밤 ×10과 곱해 ×300이 되지 않는다
        assertThat(sql).doesNotContain("THEN 10");
        assertThat(sql).isEqualTo(RouteMode.SAFE.edgesSql(ENV, false, true));
    }

    @Test
    void safeAvoidsFloodZonesOnlyDuringRainAlert() {
        assertThat(RouteMode.SAFE.edgesSql(ENV, false, false)).doesNotContain("in_flood_zone");
        assertThat(RouteMode.SAFE.edgesSql(ENV, true, false)).doesNotContain("in_flood_zone");
    }

    @Test
    void rainAlertDoesNotChangeOtherModes() {
        for (RouteMode mode : new RouteMode[]{RouteMode.SHORTEST, RouteMode.HEAT, RouteMode.RAIN}) {
            assertThat(mode.edgesSql(ENV, false, true)).isEqualTo(mode.edgesSql(ENV, false, false));
            assertThat(mode.edgesSql(ENV, true, true)).isEqualTo(mode.edgesSql(ENV, true, false));
        }
    }

    @Test
    void underpassFactorsMatchComputeCostsAndRainExceedsNight() {
        assertThat(RouteMode.RAIN_ALERT_UNDERPASS_FACTOR).isEqualTo(30);
        assertThat(RouteMode.ROAD_UNDERPASS_FACTOR).isEqualTo(30);
        assertThat(RouteMode.RAIN_ALERT_UNDERPASS_FACTOR).isGreaterThan(RouteMode.NIGHT_UNDERPASS_FACTOR);
    }

    @Test
    void shortestAndRainIgnoreNight() {
        for (RouteMode mode : new RouteMode[]{RouteMode.SHORTEST, RouteMode.RAIN}) {
            assertThat(mode.edgesSql(ENV, true)).isEqualTo(mode.edgesSql(ENV, false));
        }
    }
}
