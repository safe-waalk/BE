package com.safewalk.route;

import com.safewalk.route.dto.Coordinate;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FirstFloodedEdgeTest {

    private static RouteEdge edge(long id, boolean flooded, Coordinate... points) {
        return new RouteEdge(id, 100, 0, flooded, false, null, List.of(points));
    }

    @Test
    void picksTheFirstFloodedEdgeInTravelOrder() {
        Coordinate a = new Coordinate(37.50, 127.00);
        Coordinate b = new Coordinate(37.51, 127.01);
        Coordinate c = new Coordinate(37.52, 127.02);
        List<RouteEdge> edges = List.of(edge(1, false, a, b), edge(2, true, b, c), edge(3, true, c, a));

        RouteEdge first = RouteService.firstFloodedEdge(edges).orElseThrow();
        assertThat(first.edgeId()).isEqualTo(2);
        assertThat(first.points().get(0)).isEqualTo(b); // 침수 구간에 들어서는 점
    }

    @Test
    void noFloodedEdgeMeansNoEntryPoint() {
        assertThat(RouteService.firstFloodedEdge(List.of(edge(1, false, new Coordinate(37.5, 127.0))))).isEmpty();
    }

    @Test
    void floodNearRuleMatchesComputeCosts() {
        assertThat(RouteService.FLOOD_NEAR_M).isEqualTo(10.0);
    }
}
