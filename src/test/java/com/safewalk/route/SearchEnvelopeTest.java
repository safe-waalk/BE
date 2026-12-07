package com.safewalk.route;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class SearchEnvelopeTest {

    @Test
    void marginExpandsBothAxesByMeters() {
        SearchEnvelope e = SearchEnvelope.around(37.58, 127.00, 37.59, 127.01, 1000);

        // 위도 1000m ≈ 0.008983도, 경도는 cos(37.585°)로 나눠 ≈ 0.011337도
        assertThat(e.minLat()).isCloseTo(37.58 - 0.008983, within(1e-5));
        assertThat(e.maxLat()).isCloseTo(37.59 + 0.008983, within(1e-5));
        assertThat(e.minLng()).isCloseTo(127.00 - 0.011337, within(1e-5));
        assertThat(e.maxLng()).isCloseTo(127.01 + 0.011337, within(1e-5));
    }

    @Test
    void cornersAreOrderedRegardlessOfPointOrder() {
        SearchEnvelope a = SearchEnvelope.around(37.59, 127.01, 37.58, 127.00, 500);
        SearchEnvelope b = SearchEnvelope.around(37.58, 127.00, 37.59, 127.01, 500);
        assertThat(a).isEqualTo(b);
        assertThat(a.minLat()).isLessThan(a.maxLat());
        assertThat(a.minLng()).isLessThan(a.maxLng());
    }

    @Test
    void sqlUsesDotDecimalAndLngLatOrder() {
        String sql = new SearchEnvelope(37.5, 126.9, 37.6, 127.1).toSql();
        assertThat(sql).isEqualTo("ST_MakeEnvelope(126.9000000, 37.5000000, 127.1000000, 37.6000000, 4326)");
    }

    @Test
    void distanceMatchesKnownSegment() {
        // 한성대입구역 → 한성대학교 직선 약 740m
        double d = SearchEnvelope.distanceMeters(37.5884, 127.0062, 37.5826, 127.0103);
        assertThat(d).isBetween(700.0, 780.0);
    }
}
