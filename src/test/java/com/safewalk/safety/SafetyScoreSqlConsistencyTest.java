package com.safewalk.safety;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** 간선 점수 SQL(02-score.sql)이 Java 계산기와 같은 기준값·가중치를 쓰는지 확인한다. */
class SafetyScoreSqlConsistencyTest {

    @Test
    void sqlUsesSameKnotsAndWeights() throws Exception {
        String sql = Files.readString(Path.of("db/safety-score/02-score.sql"));

        assertThat(sql).contains(
                SafetyScoreCalculator.CCTV_DENSITY.toSqlArray(),
                SafetyScoreCalculator.CCTV_NEAR.toSqlArray(),
                SafetyScoreCalculator.LIGHT_DENSITY.toSqlArray(),
                SafetyScoreCalculator.LIGHT_NEAR.toSqlArray(),
                SafetyScoreCalculator.BELL_NEAR.toSqlArray(),
                SafetyScoreCalculator.COMPOSITE.toSqlArray(),
                "light_cnt_1km >= " + SafetyScoreCalculator.LIGHT_COVERAGE_MIN_COUNT,
                "bell_cnt_1km >= " + SafetyScoreCalculator.BELL_COVERAGE_MIN_COUNT,
                "0.30 * CASE WHEN f.cctv_per_100m",
                "0.25 * (1 - safety_curve(f.cctv_near_m",
                "0.15 * CASE WHEN f.light_per_100m",
                "0.15 * (1 - safety_curve(f.light_near_m",
                "0.15 * (1 - safety_curve(f.bell_near_m",
                "40.0 + 60.0 * safety_curve",
                "1 - 0.04 * LEAST(10");
    }
}
