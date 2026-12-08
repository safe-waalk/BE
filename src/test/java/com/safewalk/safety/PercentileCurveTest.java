package com.safewalk.safety;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class PercentileCurveTest {

    @Test
    void interpolatesBetweenKnots() {
        PercentileCurve curve = new PercentileCurve(0, 10, 20);

        assertThat(curve.quantile(-1)).isEqualTo(0.0);
        assertThat(curve.quantile(0)).isEqualTo(0.0);
        assertThat(curve.quantile(5)).isCloseTo(0.25, within(1e-12));
        assertThat(curve.quantile(10)).isCloseTo(0.5, within(1e-12));
        assertThat(curve.quantile(15)).isCloseTo(0.75, within(1e-12));
        assertThat(curve.quantile(20)).isEqualTo(1.0);
        assertThat(curve.quantile(99)).isEqualTo(1.0);
    }

    @Test
    void repeatedKnotTakesHighestQuantile() {
        // 거리 300m 상한처럼 같은 값이 여러 분위수에 걸친 경우
        PercentileCurve curve = new PercentileCurve(0, 100, 300, 300, 300);

        assertThat(curve.quantile(300)).isEqualTo(1.0);
        assertThat(curve.quantile(200)).isCloseTo(0.375, within(1e-12));
    }

    @Test
    void rejectsUnsortedKnots() {
        assertThatThrownBy(() -> new PercentileCurve(3, 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
