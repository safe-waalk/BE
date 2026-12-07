package com.safewalk.route;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SnapSqlTest {

    @Test
    void snapsOnlyToMainComponentWhenKnown() {
        assertThat(RouteService.nearestNodeSql(true))
                .contains("WHERE component = :component")
                .contains("ORDER BY the_geom <-> ");
        assertThat(RouteService.nearestNodeSql(false)).doesNotContain("component");
    }

    @Test
    void maxSnapDistanceIs500m() {
        assertThat(RouteService.MAX_SNAP_DISTANCE_M).isEqualTo(500.0);
    }
}
