package com.safewalk;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {

	private final JdbcTemplate jdbcTemplate;

	public HealthController(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	/** liveness: 프로세스가 요청을 받을 수 있는지만 본다. DB를 건드리지 않아 DB 장애 때 재시작 루프를 만들지 않는다 */
	@GetMapping("/api/health")
	public Map<String, Object> live() {
		return Map.of("status", "ok");
	}

	/** readiness: DB 연결까지 확인한다. 실패하면 503(GlobalExceptionHandler) */
	@GetMapping("/api/health/db")
	public Map<String, Object> checkDb() {
		// DB 버전 같은 내부 정보는 내보내지 않는다(공개 헬스체크)
		jdbcTemplate.queryForObject("SELECT 1", Integer.class);
		return Map.of("status", "ok");
	}

	@GetMapping("/api/health/db/counts")
	public Map<String, Object> checkTableCounts() {
		// 공개 데이터 레이어만. 사용자 신고(report) 건수는 내보내지 않는다.
		String[] tables = {"crime_zone", "cctv", "security_light", "safety_bell", "ways", "cooling_shelter", "flood_trace"};
		Map<String, Object> counts = new java.util.LinkedHashMap<>();
		for (String table : tables) {
			Integer count = jdbcTemplate.queryForObject(
					"SELECT CASE WHEN to_regclass('" + table + "') IS NULL THEN 0 ELSE (SELECT GREATEST(0, reltuples)::bigint FROM pg_class WHERE oid = to_regclass('" + table + "')) END",
					Integer.class);
			counts.put(table, count);
		}
		return counts;
	}
}
