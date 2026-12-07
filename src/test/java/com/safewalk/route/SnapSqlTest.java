package com.safewalk.route;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SnapSqlTest {

    private static RouteService.Snap snap(long edge, double fraction, Long component) {
        return new RouteService.Snap(edge, 10, 20, fraction, 400.0, component);
    }

    @Test
    void snapsOnlyToEdgesOfMainComponentWhenKnown() {
        assertThat(RouteService.nearestEdgeSql(true))
                .contains("JOIN ways_vertices_pgr v ON v.id = w.source")
                .contains("WHERE v.component = :component")
                .contains("v.component,")
                .contains("ST_LineLocatePoint(w.the_geom, p.geom)")
                .contains("ORDER BY w.the_geom <-> p.geom");
        assertThat(RouteService.nearestEdgeSql(false)).doesNotContain("component");
    }

    @Test
    void snapLimits() {
        assertThat(RouteService.MAX_SNAP_DISTANCE_M).isEqualTo(500.0);
        assertThat(RouteService.MIN_ROUTE_DISTANCE_M).isEqualTo(20.0);
    }

    @Test
    void differentComponentsAreRejectedButUnknownComponentsAreNot() {
        assertThat(RouteService.inSameComponent(snap(1, 0.1, 1L), snap(2, 0.1, 1L))).isTrue();
        assertThat(RouteService.inSameComponent(snap(1, 0.1, 1L), snap(2, 0.1, 7L))).isFalse();
        assertThat(RouteService.inSameComponent(snap(1, 0.1, null), snap(2, 0.1, 7L))).isTrue();
    }

    @Test
    void samePointMeansSameEdgeWithinOneMetre() {
        assertThat(snap(1, 0.5, 1L).samePointAs(snap(1, 0.501, 1L))).isTrue();   // 0.4m
        assertThat(snap(1, 0.5, 1L).samePointAs(snap(1, 0.6, 1L))).isFalse();    // 40m
        assertThat(snap(1, 0.5, 1L).samePointAs(snap(2, 0.5, 1L))).isFalse();
    }

    @Test
    void nearestVertexIsTheCloserEndOfTheEdge() {
        assertThat(snap(1, 0.2, 1L).nearestVertex()).isEqualTo(10);
        assertThat(snap(1, 0.8, 1L).nearestVertex()).isEqualTo(20);
    }

    @Test
    void routeSqlInsertsSnapPointsIntoPgrWithPoints() {
        String sql = RouteService.routeEdgesSql("SELECT x FROM ways WHERE highway = 'steps'",
                snap(111, 0.25, 1L), snap(222, 0.75, 1L));
        assertThat(sql)
                .contains("pgr_withPoints('SELECT x FROM ways WHERE highway = ''steps''', "
                        + "'SELECT 1 AS pid, 111::bigint AS edge_id, 0.25::float8 AS fraction UNION ALL "
                        + "SELECT 2 AS pid, 222::bigint AS edge_id, 0.75::float8 AS fraction', "
                        + "-1, -2, directed := false, details := false)")
                .contains("VALUES (-1::bigint, 0.25::float8), (-2::bigint, 0.75::float8)")
                .contains("ST_LineSubstring");
    }

    @Test
    void snapAtEdgeEndStartsFromThatVertex() {
        assertThat(snap(1, 0.0, 1L).vertex()).isEqualTo(10L);
        assertThat(snap(1, 1.0, 1L).vertex()).isEqualTo(20L);
        assertThat(snap(1, 0.5, 1L).vertex()).isNull();
        String sql = RouteService.routeEdgesSql("SELECT 1", snap(111, 1.0, 1L), snap(222, 0.5, 1L));
        assertThat(sql).contains("'SELECT 2 AS pid, 222::bigint AS edge_id, 0.5::float8 AS fraction', 20, -2,");
        String both = RouteService.routeEdgesSql("SELECT 1", snap(111, 0.0, 1L), snap(222, 1.0, 1L));
        assertThat(both).contains("WHERE false', 10, 20,");
    }

    @Test
    void differentEdgesMeetingAtTheSameVertexAreTheSamePoint() {
        RouteService.Snap a = new RouteService.Snap(1, 10, 20, 1.0, 100, 1L);
        RouteService.Snap b = new RouteService.Snap(2, 20, 30, 0.0, 100, 1L);
        assertThat(a.samePointAs(b)).isTrue();
    }
}
