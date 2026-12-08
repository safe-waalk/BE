package com.safewalk.safety.dto;

/**
 * 0~100, 높을수록 안전. score = baseScore + cctvBonus + lightBonus + bellBonus - crimePenalty (반올림 전).
 * lightDataAvailable/bellDataAvailable가 false면 그 지역은 해당 시설 공공데이터가 없어 점수에서 뺐다는 뜻이다.
 */
public record SafetyScoreResponse(
        int score,
        double baseScore,
        double crimePenalty,
        double cctvBonus,
        double lightBonus,
        double bellBonus,
        boolean lightDataAvailable,
        boolean bellDataAvailable
) {
}
