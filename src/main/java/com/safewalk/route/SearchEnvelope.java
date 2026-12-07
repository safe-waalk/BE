package com.safewalk.route;

import java.util.Locale;

/**
 * 경로·연결성 탐색에 쓸 위경도 사각형(EPSG:4326). 그래프를 이 범위 안의 간선으로만 잘라 탐색한다.
 * 미터 여유는 위도 1도 ≈ 111,320m, 경도는 중심 위도 코사인으로 보정해 도(degree)로 바꾼다.
 */
record SearchEnvelope(double minLat, double minLng, double maxLat, double maxLng) {

    private static final double METERS_PER_DEGREE_LAT = 111_320.0;

    /** 두 점을 감싸는 사각형을 사방으로 marginMeters만큼 넓힌다. */
    static SearchEnvelope around(double lat1, double lng1, double lat2, double lng2, double marginMeters) {
        double midLat = (lat1 + lat2) / 2.0;
        double dLat = marginMeters / METERS_PER_DEGREE_LAT;
        double dLng = marginMeters / (METERS_PER_DEGREE_LAT * Math.max(0.01, Math.cos(Math.toRadians(midLat))));
        return new SearchEnvelope(
                Math.min(lat1, lat2) - dLat, Math.min(lng1, lng2) - dLng,
                Math.max(lat1, lat2) + dLat, Math.max(lng1, lng2) + dLng);
    }

    static SearchEnvelope around(double lat, double lng, double marginMeters) {
        return around(lat, lng, lat, lng, marginMeters);
    }

    /** 두 점 사이 직선거리(m, haversine). */
    static double distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dp = p2 - p1;
        double dl = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * 6_371_008.8 * Math.asin(Math.sqrt(a));
    }

    String toSql() {
        return String.format(Locale.ROOT, "ST_MakeEnvelope(%.7f, %.7f, %.7f, %.7f, 4326)", minLng, minLat, maxLng, maxLat);
    }
}
