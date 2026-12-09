package com.safewalk.safety;

import com.safewalk.LocalDbIntegrationTest;
import com.safewalk.safety.dto.SafetyLayerResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@LocalDbIntegrationTest
class SafetyLayerQueryServiceIntegrationTest {

    @Autowired
    private SafetyLayerQueryService safetyLayerQueryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void onlyQueriesRequestedLayers() {
        SafetyLayerResponse response = safetyLayerQueryService.getLayers(
                -1.0, -161.0, 1.0, -159.0, Set.of("cctv"));

        assertThat(response.cctv()).isNotNull();
        assertThat(response.securityLight()).isNull();
        assertThat(response.safetyBell()).isNull();
        assertThat(response.crimeZone()).isNull();
    }

    @Test
    void findsRealCctvPointWithinBounds() {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT ST_Y(geom) AS lat, ST_X(geom) AS lng FROM cctv LIMIT 1");
        double lat = ((Number) row.get("lat")).doubleValue();
        double lng = ((Number) row.get("lng")).doubleValue();

        SafetyLayerResponse response = safetyLayerQueryService.getLayers(
                lat - 0.01, lng - 0.01, lat + 0.01, lng + 0.01, Set.of("cctv"));

        assertThat(response.cctv()).isNotEmpty();
        assertThat(response.securityLight()).isNull();
    }

    @Test
    void crimeZoneLayerReturnsOnlyHighGradesHighestFirst() {
        // 서울 전체 범위: 실데이터든 픽스처든 높은 등급부터, 표시 기준 미만은 빠진다
        SafetyLayerResponse response = safetyLayerQueryService.getLayers(
                37.40, 126.73, 37.72, 127.27, Set.of("crimeZone"));

        assertThat(response.crimeZone()).allSatisfy(z ->
                assertThat(z.grade()).isGreaterThanOrEqualTo(SafetyLayerQueryService.CRIME_ZONE_MIN_DISPLAY_GRADE));
        for (int i = 1; i < response.crimeZone().size(); i++) {
            assertThat(response.crimeZone().get(i).grade()).isLessThanOrEqualTo(response.crimeZone().get(i - 1).grade());
        }
    }
}
