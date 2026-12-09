package com.safewalk.safety;

import com.safewalk.safety.dto.CrimeZoneSummary;
import com.safewalk.safety.dto.InfraSummary;
import com.safewalk.safety.dto.SafetyFeatures;
import com.safewalk.safety.dto.SafetySummaryResponse;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;

@Service
public class SafetyQueryService {

    private static final double CCTV_RADIUS_M = 150.0;
    private static final double SECURITY_LIGHT_RADIUS_M = 100.0;
    private static final double SAFETY_BELL_RADIUS_M = 100.0;
    private static final double CRIME_ZONE_RADIUS_M = 150.0;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public SafetyQueryService(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public SafetySummaryResponse getSummary(double lat, double lng) {
        return new SafetySummaryResponse(
                queryInfra("cctv", lat, lng, CCTV_RADIUS_M),
                queryInfra("security_light", lat, lng, SECURITY_LIGHT_RADIUS_M),
                queryInfra("safety_bell", lat, lng, SAFETY_BELL_RADIUS_M),
                queryCrimeZone(lat, lng, CRIME_ZONE_RADIUS_M)
        );
    }

    private InfraSummary queryInfra(String table, double lat, double lng, double radiusMeters) {
        // table은 이 클래스 내부 상수 호출로만 전달되며 외부 입력을 받지 않으므로 SQL Injection 위험 없음
        String sql = "SELECT COUNT(*) AS cnt, "
                + "MIN(ST_Distance(geom::geography, ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography)) AS nearest "
                + "FROM " + table + " "
                + "WHERE ST_DWithin(geom::geography, ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography, :radius)";

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("lat", lat)
                .addValue("lng", lng)
                .addValue("radius", radiusMeters);

        return jdbcTemplate.queryForObject(sql, params, (ResultSet rs, int rowNum) -> new InfraSummary(
                rs.getInt("cnt"),
                rs.getObject("nearest") == null ? null : rs.getDouble("nearest")
        ));
    }

    private CrimeZoneSummary queryCrimeZone(double lat, double lng, double radiusMeters) {
        String sql = "SELECT COUNT(*) AS cnt, "
                + "MIN(ST_Distance(geom::geography, ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography)) AS nearest, "
                + "MAX(grade) AS max_grade "
                + "FROM crime_zone "
                + "WHERE ST_DWithin(geom::geography, ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography, :radius)";

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("lat", lat)
                .addValue("lng", lng)
                .addValue("radius", radiusMeters);

        return jdbcTemplate.queryForObject(sql, params, (ResultSet rs, int rowNum) -> new CrimeZoneSummary(
                rs.getInt("cnt"),
                rs.getObject("nearest") == null ? null : rs.getDouble("nearest"),
                rs.getObject("max_grade") == null ? null : rs.getInt("max_grade")
        ));
    }

    /**
     * 안전 점수용 원자료. 간선 점수(db/safety-score/01-features.sql)와 같은 반경·상한을 쓴다.
     * 지점은 길이 50m 간선으로 보아 "100m당 개수 = 개수 × 2"로 맞춘다.
     */
    public SafetyFeatures getScoreFeatures(double lat, double lng) {
        String sql = """
                WITH p AS (SELECT ST_Transform(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326), 5179) AS g)
                SELECT
                    (SELECT COUNT(*) FROM cctv c, p WHERE ST_DWithin(ST_Transform(c.geom, 5179), p.g, 50)
                         AND c.geom && ST_Expand(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326), 0.01)) * 2.0 AS cctv_per_100m,
                    COALESCE((SELECT ST_Distance(ST_Transform(c.geom, 5179), p.g) FROM cctv c, p
                         WHERE c.geom && ST_Expand(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326), 0.01)
                         ORDER BY ST_Transform(c.geom, 5179) <-> p.g LIMIT 1), 300.0) AS cctv_near_m,
                    (SELECT COUNT(*) FROM security_light s, p WHERE ST_DWithin(ST_Transform(s.geom, 5179), p.g, 30)
                         AND s.geom && ST_Expand(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326), 0.01)) * 2.0 AS light_per_100m,
                    COALESCE((SELECT ST_Distance(ST_Transform(s.geom, 5179), p.g) FROM security_light s, p
                         WHERE s.geom && ST_Expand(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326), 0.01)
                         ORDER BY ST_Transform(s.geom, 5179) <-> p.g LIMIT 1), 300.0) AS light_near_m,
                    COALESCE((SELECT ST_Distance(ST_Transform(b.geom, 5179), p.g) FROM safety_bell b, p
                         WHERE b.geom && ST_Expand(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326), 0.01)
                         ORDER BY ST_Transform(b.geom, 5179) <-> p.g LIMIT 1), 300.0) AS bell_near_m,
                    -- 범죄주의구간은 등급 있는 보행 간선의 중점이다. 지점에서 가장 가까운 간선 중점(60m 안)의 등급을 쓴다
                    COALESCE((SELECT z.grade FROM crime_zone z, p WHERE ST_DWithin(ST_Transform(z.geom, 5179), p.g, 60)
                         AND z.geom && ST_Expand(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326), 0.01)
                         ORDER BY ST_Transform(z.geom, 5179) <-> p.g LIMIT 1), 0) AS crime_grade,
                    (SELECT COUNT(*) FROM security_light s, p WHERE ST_DWithin(ST_Transform(s.geom, 5179), p.g, 1000)
                         AND s.geom && ST_Expand(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326), 0.015)) AS light_cnt_1km,
                    (SELECT COUNT(*) FROM safety_bell b, p WHERE ST_DWithin(ST_Transform(b.geom, 5179), p.g, 1000)
                         AND b.geom && ST_Expand(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326), 0.015)) AS bell_cnt_1km
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("lat", lat)
                .addValue("lng", lng);
        return jdbcTemplate.queryForObject(sql, params, (ResultSet rs, int rowNum) -> new SafetyFeatures(
                rs.getDouble("cctv_per_100m"),
                Math.min(300.0, rs.getDouble("cctv_near_m")),
                rs.getDouble("light_per_100m"),
                Math.min(300.0, rs.getDouble("light_near_m")),
                Math.min(300.0, rs.getDouble("bell_near_m")),
                rs.getDouble("crime_grade"),
                rs.getInt("light_cnt_1km"),
                rs.getInt("bell_cnt_1km")
        ));
    }
}
