package com.safewalk.safety;

import com.safewalk.safety.dto.SafetyFeatures;
import com.safewalk.safety.dto.SafetyScoreResponse;

/**
 * 안전 점수(0~100). 서울 보행 간선 전체의 실측 분포를 기준으로 한 백분위 점수다.
 *
 * <ol>
 *   <li>시설별 원자료를 서울 분포상 백분위(0~1)로 바꾼다. 가까울수록, 촘촘할수록 높다.</li>
 *   <li>항목별 가중 평균을 낸다. 보안등·안심벨 공공데이터가 없는 지역(1km 안에 거의 없음)은
 *       "어둡다"로 보지 않고 그 항목을 빼고 나머지 비중으로 다시 나눈다.</li>
 *   <li>가중 평균을 다시 서울 간선 분포상 백분위로 바꿔 BASE~100에 펼친다. 그래서 서울 간선의
 *       중앙값이 70점 근처, 하위 10%가 46점 근처에 온다.</li>
 *   <li>범죄주의구역 등급(0~10)만큼 깎는다. 10등급이면 40%를 깎는다.</li>
 * </ol>
 * 같은 기준값과 식이 db/safety-score/02-score.sql에 있다. 기준값을 바꾸면 그 파일도 함께 바꾼다
 * (SafetyScoreSqlConsistencyTest가 확인한다).
 */
public class SafetyScoreCalculator {

    static final double BASE_SCORE = 40.0;
    static final double SPREAD = 100.0 - BASE_SCORE;

    static final double W_CCTV_DENSITY = 0.30;
    static final double W_CCTV_NEAR = 0.25;
    static final double W_LIGHT_DENSITY = 0.15;
    static final double W_LIGHT_NEAR = 0.15;
    static final double W_BELL_NEAR = 0.15;

    /** 1km 안에 이보다 적으면 그 지역은 해당 시설 데이터가 수록되지 않은 것으로 본다. */
    static final int LIGHT_COVERAGE_MIN_COUNT = 20;
    static final int BELL_COVERAGE_MIN_COUNT = 5;

    static final double CRIME_PENALTY_PER_GRADE = 0.04;
    static final double CRIME_MAX_GRADE = 10.0;

    // ---- 서울 실데이터 분위수(0%, 5%, ..., 100%). db/safety-score/knots.sql로 다시 뽑는다 ----
    static final PercentileCurve CCTV_DENSITY = new PercentileCurve(
            0.0240, 0.9777, 1.4366, 1.8223, 2.0000, 2.0000, 2.0000, 2.0000, 2.0000, 2.0353, 2.9277, 3.8036, 4.0000, 4.0000, 4.0000, 5.7371, 6.0000, 7.7815, 8.5537, 12.0919, 134.0000);
    static final PercentileCurve CCTV_NEAR = new PercentileCurve(
            0.0000, 1.9742, 3.7540, 5.7593, 8.2128, 11.4977, 15.6779, 20.5381, 25.6133, 30.8458, 36.4022, 42.5385, 49.6230, 57.7530, 67.6765, 80.7963, 98.9853, 126.3325, 182.1726, 300.0000, 300.0000);
    static final PercentileCurve LIGHT_DENSITY = new PercentileCurve(
            0.0366, 1.4155, 2.0000, 2.0000, 2.9576, 4.0000, 4.1242, 6.0000, 6.0000, 8.0000, 8.0000, 9.9368, 10.0000, 11.8359, 12.0000, 14.0000, 14.4758, 16.0000, 18.0000, 22.0000, 230.0000);
    static final PercentileCurve LIGHT_NEAR = new PercentileCurve(
            0.0006, 3.2717, 5.6002, 7.2439, 8.7444, 10.4648, 12.9094, 16.8341, 22.5217, 29.6617, 38.7007, 51.1468, 69.4653, 93.9192, 129.0442, 174.2393, 233.9629, 300.0000, 300.0000, 300.0000, 300.0000);
    static final PercentileCurve BELL_NEAR = new PercentileCurve(
            0.0000, 3.2433, 6.2482, 10.2086, 16.0839, 23.1104, 29.8443, 36.7460, 44.1288, 52.1411, 60.9165, 71.2883, 84.3177, 100.5531, 121.8487, 150.2776, 189.7509, 241.2070, 300.0000, 300.0000, 300.0000);
    static final PercentileCurve COMPOSITE = new PercentileCurve(
            0.0000, 0.0439, 0.0824, 0.1110, 0.1373, 0.1645, 0.1962, 0.2368, 0.3002, 0.3566, 0.4024, 0.4447, 0.4842, 0.5231, 0.5622, 0.6032, 0.6467, 0.6944, 0.7464, 0.8092, 0.9788);

    public SafetyScoreResponse calculate(SafetyFeatures f) {
        boolean lightAvailable = f.lightCountWithin1km() >= LIGHT_COVERAGE_MIN_COUNT;
        boolean bellAvailable = f.bellCountWithin1km() >= BELL_COVERAGE_MIN_COUNT;

        double cctv = W_CCTV_DENSITY * density(CCTV_DENSITY, f.cctvPer100m())
                + W_CCTV_NEAR * proximity(CCTV_NEAR, f.cctvNearM());
        double light = lightAvailable
                ? W_LIGHT_DENSITY * density(LIGHT_DENSITY, f.lightPer100m()) + W_LIGHT_NEAR * proximity(LIGHT_NEAR, f.lightNearM())
                : 0.0;
        double bell = bellAvailable ? W_BELL_NEAR * proximity(BELL_NEAR, f.bellNearM()) : 0.0;

        double weightSum = W_CCTV_DENSITY + W_CCTV_NEAR
                + (lightAvailable ? W_LIGHT_DENSITY + W_LIGHT_NEAR : 0.0)
                + (bellAvailable ? W_BELL_NEAR : 0.0);
        double weighted = cctv + light + bell;
        double composite = weighted / weightSum;

        double gained = SPREAD * COMPOSITE.quantile(composite);
        double beforeCrime = BASE_SCORE + gained;
        double grade = clamp(f.crimeGrade(), 0.0, CRIME_MAX_GRADE);
        double crimePenalty = beforeCrime * CRIME_PENALTY_PER_GRADE * grade;

        // 얻은 점수(gained)를 항목별 기여 비율대로 나눠 내역이 점수와 정확히 맞게 한다
        double cctvBonus = weighted == 0.0 ? 0.0 : gained * cctv / weighted;
        double lightBonus = weighted == 0.0 ? 0.0 : gained * light / weighted;
        double bellBonus = weighted == 0.0 ? 0.0 : gained * bell / weighted;

        int score = (int) Math.round(clamp(beforeCrime - crimePenalty, 0.0, 100.0));
        return new SafetyScoreResponse(score, BASE_SCORE, crimePenalty, cctvBonus, lightBonus, bellBonus,
                lightAvailable, bellAvailable);
    }

    /** 0개면 0, 있으면 "시설이 있는 간선" 중 백분위. 절반 이상 간선에 시설이 없어 0을 따로 뗀다. */
    private static double density(PercentileCurve curve, double per100m) {
        return per100m <= 0.0 ? 0.0 : curve.quantile(per100m);
    }

    /** 가까울수록 1. 300m 상한(=주변에 없음)은 0. */
    private static double proximity(PercentileCurve curve, double nearestMeters) {
        return 1.0 - curve.quantile(nearestMeters);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
