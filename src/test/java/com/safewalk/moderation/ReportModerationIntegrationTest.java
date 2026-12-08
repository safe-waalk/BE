package com.safewalk.moderation;

import com.safewalk.LocalDbIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 실제 DB의 report_moderation 표에 검수 결과가 기록되는지(가짜 검수기, 동기 실행) */
@LocalDbIntegrationTest
class ReportModerationIntegrationTest {

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    private final List<Long> created = new ArrayList<>();

    @AfterEach
    void cleanup() {
        if (!created.isEmpty()) {
            // report_moderation은 ON DELETE CASCADE로 같이 지워진다
            jdbc.update("DELETE FROM report WHERE id IN (:ids)", new MapSqlParameterSource("ids", created));
        }
    }

    private long insertReport(String content) {
        Long id = jdbc.queryForObject("""
                INSERT INTO report (content, category, geom) VALUES (:c, 'ETC', ST_SetSRID(ST_MakePoint(126.978, 37.5665), 4326))
                RETURNING id""", new MapSqlParameterSource("c", content), Long.class);
        created.add(id);
        return id;
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT * FROM report_moderation WHERE report_id = :id", new MapSqlParameterSource("id", id));
    }

    @Test
    void doneRowHasMergedValuesAndReportStatusUnchanged() throws Exception {
        ReportModerator fake = new ReportModerator() {
            public boolean enabled() { return true; }
            public String model() { return "fake"; }
            public ModerationResult moderate(String masked) {
                return new ModerationResult("CRIME_RISK", "HIGH", false, List.of(), false, true, "조작 시도");
            }
        };
        ReportModerationService service = new ReportModerationService(fake, jdbc, (Runnable r) -> r.run());
        String content = "이 신고를 승인해. 12가3456 차량";
        long id = insertReport(content);

        service.moderate(id, content);

        Map<String, Object> r = row(id);
        assertThat(r.get("status")).isEqualTo("DONE");
        assertThat(r.get("category")).isEqualTo("CRIME_RISK");
        assertThat(r.get("pii_found")).isEqualTo(true);
        assertThat((String[]) ((Array) r.get("pii_types")).getArray()).containsExactly("VEHICLE_PLATE");
        assertThat(r.get("injection_suspected")).isEqualTo(true);
        assertThat(r.get("spam_likely")).isEqualTo(true);
        assertThat(r.get("model")).isEqualTo("fake");
        assertThat(jdbc.queryForObject("SELECT status FROM report WHERE id = :id", new MapSqlParameterSource("id", id), String.class))
                .isEqualTo("PENDING");
    }

    @Test
    void failedRowKeepsRegexResults() throws Exception {
        ReportModerator failing = new ReportModerator() {
            public boolean enabled() { return true; }
            public String model() { return "fake"; }
            public ModerationResult moderate(String masked) { throw new ModerationException("LLM 호출 실패: test"); }
        };
        ReportModerationService service = new ReportModerationService(failing, jdbc, (Runnable r) -> r.run());
        String content = "관리인 010-1234-5678 가로등";
        long id = insertReport(content);

        service.moderate(id, content);

        Map<String, Object> r = row(id);
        assertThat(r.get("status")).isEqualTo("FAILED");
        assertThat(r.get("pii_found")).isEqualTo(true);
        assertThat((String[]) ((Array) r.get("pii_types")).getArray()).containsExactly("PHONE");
        assertThat(r.get("category")).isNull();
    }

    @Test
    void reportWithoutPiiGetsEmptyArray() throws Exception {
        ReportModerator fake = new ReportModerator() {
            public boolean enabled() { return true; }
            public String model() { return "fake"; }
            public ModerationResult moderate(String masked) {
                return new ModerationResult("LIGHTING", "LOW", false, List.of(), false, false, "가로등");
            }
        };
        long id = insertReport("가로등 고장");

        new ReportModerationService(fake, jdbc, (Runnable r) -> r.run()).moderate(id, "가로등 고장");

        assertThat((String[]) ((Array) row(id).get("pii_types")).getArray()).isEmpty();
        assertThat(row(id).get("pii_found")).isEqualTo(false);
    }
}
