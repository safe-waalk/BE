package com.safewalk.route;

import com.safewalk.route.dto.Coordinate;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RouteWktTest {

    @Test
    void routeBecomesOneLineStringInLngLatOrder() {
        String wkt = RouteService.routeWkt(List.of(
                new Coordinate(37.5884, 127.0062),
                new Coordinate(37.5880, 127.0065),
                new Coordinate(37.58761234567, 127.00701234567)));

        assertThat(wkt).isEqualTo(
                "LINESTRING(127.0062000 37.5884000, 127.0065000 37.5880000, 127.0070123 37.5876123)");
    }

    @Test
    void singleCoordinateBecomesPoint() {
        assertThat(RouteService.routeWkt(List.of(new Coordinate(37.5, 127.0))))
                .isEqualTo("POINT(127.0000000 37.5000000)");
    }
}
