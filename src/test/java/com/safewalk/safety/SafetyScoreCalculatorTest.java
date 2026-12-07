package com.safewalk.safety;

import com.safewalk.safety.dto.SafetyFeatures;
import com.safewalk.safety.dto.SafetyScoreResponse;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class SafetyScoreCalculatorTest {

    private final SafetyScoreCalculator calculator = new SafetyScoreCalculator();

    /** 주변에 아무 시설도 없는 지점(보안등·안심벨 자료는 수록된 지역). */
    private static SafetyFeatures empty() {
        return new SafetyFeatures(0, 300, 0, 300, 300, 0, 500, 100);
    }

    /** 시설이 아주 촘촘한 지점. */
    private static SafetyFeatures dense() {
        return new SafetyFeatures(50, 0, 50, 0, 0, 0, 500, 100);
    }

    @Test
    void noInfraYieldsBaseScore() {
        SafetyScoreResponse r = calculator.calculate(empty());

        assertThat(r.score()).isEqualTo(40);
        assertThat(r.baseScore()).isEqualTo(40.0);
        assertThat(r.cctvBonus() + r.lightBonus() + r.bellBonus()).isEqualTo(0.0);
    }

    @Test
    void denseInfraYields100() {
        SafetyScoreResponse r = calculator.calculate(dense());

        assertThat(r.score()).isEqualTo(100);
    }

    @Test
    void breakdownAddsUpToScore() {
        SafetyFeatures f = new SafetyFeatures(3, 25, 4, 15, 60, 5, 500, 100);
        SafetyScoreResponse r = calculator.calculate(f);

        double sum = r.baseScore() + r.cctvBonus() + r.lightBonus() + r.bellBonus() - r.crimePenalty();
        assertThat(r.score()).isEqualTo((int) Math.round(sum));
        assertThat(r.crimePenalty()).isGreaterThan(0.0);
    }

    @Test
    void maxCrimeGradeCutsFortyPercent() {
        SafetyFeatures clean = dense();
        SafetyFeatures crime = new SafetyFeatures(50, 0, 50, 0, 0, 10, 500, 100);

        assertThat(calculator.calculate(crime).score()).isEqualTo(60);
        assertThat(calculator.calculate(crime).crimePenalty()).isCloseTo(40.0, within(1e-9));
        assertThat(calculator.calculate(clean).crimePenalty()).isEqualTo(0.0);
    }

    @Test
    void moreCctvNeverLowersScore() {
        int previous = -1;
        for (double near = 300; near >= 0; near -= 10) {
            int score = calculator.calculate(new SafetyFeatures(0, near, 0, 300, 300, 0, 500, 100)).score();
            assertThat(score).isGreaterThanOrEqualTo(previous);
            previous = score;
        }
    }

    @Test
    void typicalStreetsSpreadAcrossTheScale() {
        // 서울 간선 하위권(시설 드묾)과 상위권(시설 촘촘)이 20점 넘게 벌어져야 경로 간 차이가 보인다
        int sparse = calculator.calculate(new SafetyFeatures(0, 120, 0, 200, 250, 0, 500, 100)).score();
        int busy = calculator.calculate(new SafetyFeatures(4, 10, 10, 8, 20, 0, 500, 100)).score();

        assertThat(busy - sparse).isGreaterThanOrEqualTo(20);
    }

    @Test
    void missingLightDatasetIsNotTreatedAsDark() {
        // 같은 CCTV·안심벨 환경에서, 보안등 자료가 없는 구(1km 안 0개)는 "보안등 없음"으로 깎이지 않는다
        SafetyFeatures noDataset = new SafetyFeatures(4, 10, 0, 300, 20, 0, 0, 100);
        SafetyFeatures darkStreet = new SafetyFeatures(4, 10, 0, 300, 20, 0, 500, 100);

        SafetyScoreResponse withoutData = calculator.calculate(noDataset);
        assertThat(withoutData.lightDataAvailable()).isFalse();
        assertThat(withoutData.lightBonus()).isEqualTo(0.0);
        assertThat(withoutData.score()).isGreaterThan(calculator.calculate(darkStreet).score());
    }

    @Test
    void missingBellDatasetIsExcluded() {
        SafetyScoreResponse r = calculator.calculate(new SafetyFeatures(4, 10, 4, 10, 300, 0, 500, 0));

        assertThat(r.bellDataAvailable()).isFalse();
        assertThat(r.bellBonus()).isEqualTo(0.0);
    }
}
