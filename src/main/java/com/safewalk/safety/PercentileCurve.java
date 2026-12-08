package com.safewalk.safety;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * 서울 실데이터에서 뽑은 분위수(knot)로 값을 0~1 백분위로 바꾸는 조각별 선형 함수.
 * knots[i]는 (i / (n-1)) 분위수 값이다. 예: 21개면 0%, 5%, ..., 100%.
 * 같은 값이 여러 분위수에 걸치면(예: 거리 상한 300m) 그 값은 가장 높은 분위수로 본다.
 * SQL 쪽 safety_curve() 함수(db/safety-score/02-score.sql)와 똑같이 계산한다.
 */
final class PercentileCurve {

    private final double[] knots;

    PercentileCurve(double... knots) {
        if (knots.length < 2) {
            throw new IllegalArgumentException("knot는 2개 이상이어야 한다");
        }
        for (int i = 1; i < knots.length; i++) {
            if (knots[i] < knots[i - 1]) {
                throw new IllegalArgumentException("knot는 오름차순이어야 한다");
            }
        }
        this.knots = knots.clone();
    }

    /** value 이하 비율(0~1). */
    double quantile(double value) {
        int last = knots.length - 1;
        if (value < knots[0]) {
            return 0.0;
        }
        if (value >= knots[last]) {
            return 1.0;
        }
        int i = 0;
        while (i < last && knots[i + 1] <= value) {
            i++;
        }
        double span = knots[i + 1] - knots[i];
        double fraction = span == 0.0 ? 0.0 : (value - knots[i]) / span;
        return (i + fraction) / last;
    }

    /** SQL 배열 리터럴(ARRAY[...]). 02-score.sql과 값이 같은지 테스트에서 비교한다. */
    String toSqlArray() {
        return Arrays.stream(knots)
                .mapToObj(v -> String.format(Locale.ROOT, "%.4f", v))
                .collect(Collectors.joining(", ", "ARRAY[", "]::float8[]"));
    }
}
