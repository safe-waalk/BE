package com.safewalk.report;

import com.safewalk.moderation.ReportModerationService;
import com.safewalk.report.dto.ReportRequest;
import com.safewalk.report.dto.ReportResponse;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

@Service
public class ReportService {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ReportModerationService moderationService;

    public ReportService(NamedParameterJdbcTemplate jdbcTemplate, ReportModerationService moderationService) {
        this.jdbcTemplate = jdbcTemplate;
        this.moderationService = moderationService;
    }

    public ReportResponse save(ReportRequest request) {
        String sql = """
                INSERT INTO report (content, category, severity, geom)
                VALUES (:content, :category, :severity, ST_SetSRID(ST_MakePoint(:lng, :lat), 4326))
                RETURNING id, content, category, severity, status,
                          ST_Y(geom) AS lat, ST_X(geom) AS lng, created_at
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("content", request.content())
                .addValue("category", request.category())
                .addValue("severity", request.severity())
                .addValue("lat", request.lat())
                .addValue("lng", request.lng());
        ReportResponse saved = jdbcTemplate.queryForObject(sql, params, ReportService::mapRow);
        // 사전 검수(꺼져 있으면 아무것도 안 함). 별도 스레드에서 돌고 실패해도 저장 응답에는 영향이 없다. 좌표는 넘기지 않는다
        if (saved != null) {
            moderationService.requestModeration(saved.id(), saved.content());
        }
        return saved;
    }

    /** 공개 목록. 좌표는 소수 4자리(약 10m)로 반올림해 정확한 집 위치가 드러나지 않게 한다 */
    public List<ReportResponse> findApproved() {
        String sql = """
                SELECT id, content, category, severity, status,
                       ROUND(ST_Y(geom)::numeric, 4) AS lat, ROUND(ST_X(geom)::numeric, 4) AS lng, created_at
                FROM report
                WHERE status = 'APPROVED'
                ORDER BY created_at DESC
                LIMIT 100
                """;
        return jdbcTemplate.query(sql, new MapSqlParameterSource(), ReportService::mapRow);
    }

    private static ReportResponse mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ReportResponse(
                rs.getLong("id"),
                rs.getString("content"),
                rs.getString("category"),
                rs.getString("severity"),
                rs.getString("status"),
                rs.getDouble("lat"),
                rs.getDouble("lng"),
                rs.getTimestamp("created_at") != null ? rs.getTimestamp("created_at").toLocalDateTime() : null
        );
    }
}
