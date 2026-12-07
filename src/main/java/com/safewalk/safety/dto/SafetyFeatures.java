package com.safewalk.safety.dto;

/**
 * 안전 점수 계산에 쓰는 원자료. 간선(db/safety-score/01-features.sql)과 지점(SafetyQueryService) 모두 같은 정의다.
 *
 * @param cctvPer100m       CCTV 50m 안 개수, 100m 길이당(지점은 길이 50m로 본다)
 * @param cctvNearM         가장 가까운 CCTV 거리, 300m 상한
 * @param lightPer100m      보안등 30m 안 개수, 100m 길이당
 * @param lightNearM        가장 가까운 보안등 거리, 300m 상한
 * @param bellNearM         가장 가까운 안심벨 거리, 300m 상한
 * @param crimeGrade        150m 안 범죄주의구역 최고 등급(0~10), 없으면 0
 * @param lightCountWithin1km 1km 안 보안등 수. 적으면 그 지역은 보안등 자료가 없다고 본다
 * @param bellCountWithin1km  1km 안 안심벨 수. 적으면 그 지역은 안심벨 자료가 없다고 본다
 */
public record SafetyFeatures(
        double cctvPer100m,
        double cctvNearM,
        double lightPer100m,
        double lightNearM,
        double bellNearM,
        double crimeGrade,
        int lightCountWithin1km,
        int bellCountWithin1km
) {
}
