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
        assertThat(RouteMode.SAFE.edgesSql(ENV, true, true)).contains("CASE WHEN in_flood_zone THEN 8 ELSE 1 END");
        assertThat(RouteMode.SAFE.edgesSql(ENV, false, false)).doesNotContain("in_flood_zone");
        assertThat(RouteMode.SAFE.edgesSql(ENV, true, false)).doesNotContain("in_flood_zone");
    }

    @Test
    void safeDuringRainAlertByDayAvoidsAllUnderpassesTimes30() {
        String sql = RouteMode.SAFE.edgesSql(ENV, false, true);
        assertThat(sql).contains("CASE WHEN underpass <> 'NONE' THEN 30 ELSE 1 END");
        assertThat(sql).doesNotContain("THEN 10");
    }

    @Test
    void safeDuringRainAlertAtNightUsesOnlyTheLargerUnderpassFactor() {
        String sql = RouteMode.SAFE.edgesSql(ENV, true, true);
        // ×30 하나만 — 밤 ×10과 곱해 ×300이 되지 않는다
        assertThat(sql).contains("CASE WHEN underpass <> 'NONE' THEN 30 ELSE 1 END");
        assertThat(sql).doesNotContain("THEN 10").doesNotContain("underpass IN");
        // cost와 reverse_cost에 한 번씩
        assertThat(sql.split("underpass", -1)).hasSize(3);
        assertThat(sql).isEqualTo(RouteMode.SAFE.edgesSql(ENV, false, true));
    }

    @Test
    void safeWithoutAlertUsesNightFactorAtNightAndNothingByDay() {
        assertThat(RouteMode.SAFE.edgesSql(ENV, true, false))
                .contains("CASE WHEN underpass IN ('PEDESTRIAN', 'ROAD') THEN 10 ELSE 1 END")
                .doesNotContain("THEN 30");
        assertThat(RouteMode.SAFE.edgesSql(ENV, false, false))
                .isEqualTo("SELECT gid AS id, source, target, COALESCE(safety_cost, cost) AS cost, "
                        + "COALESCE(safety_cost, cost) AS reverse_cost FROM ways WHERE the_geom && " + ENV.toSql());
    }

    @Test
    void rainAlertDoesNotChangeOtherModes() {
        for (RouteMode mode : new RouteMode[]{RouteMode.SHORTEST, RouteMode.HEAT, RouteMode.RAIN}) {
            assertThat(mode.edgesSql(ENV, false, true)).isEqualTo(mode.edgesSql(ENV, false, false));
            assertThat(mode.edgesSql(ENV, true, true)).isEqualTo(mode.edgesSql(ENV, true, false));
        }
    }

    @Test
    void rainAlertUnderpassFactorMatchesRainCostAndExceedsNightFactor() {
        assertThat(RouteMode.RAIN_ALERT_UNDERPASS_FACTOR).isEqualTo(30);
        assertThat(RouteMode.RAIN_ALERT_UNDERPASS_FACTOR).isGreaterThan(RouteMode.NIGHT_UNDERPASS_FACTOR);
    }

    @Test
    void otherModesIgnoreNight() {
        for (RouteMode mode : new RouteMode[]{RouteMode.SHORTEST, RouteMode.RAIN}) {
            assertThat(mode.edgesSql(ENV, true)).isEqualTo(mode.edgesSql(ENV, false));
        }
    }
}
