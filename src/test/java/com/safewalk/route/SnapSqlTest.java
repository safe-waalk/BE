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

    @Test
    void differentComponentsAreRejectedButUnknownComponentsAreNot() {
        assertThat(RouteService.inSameComponent(new RouteService.Snap(1, 1L), new RouteService.Snap(2, 1L))).isTrue();
        assertThat(RouteService.inSameComponent(new RouteService.Snap(1, 1L), new RouteService.Snap(2, 7L))).isFalse();
        assertThat(RouteService.inSameComponent(new RouteService.Snap(1, null), new RouteService.Snap(2, 7L))).isTrue();
    }

    @Test
    void snapSqlReturnsComponentWhenFiltering() {
        assertThat(RouteService.nearestNodeSql(true)).contains("id, component,");
    }
}
