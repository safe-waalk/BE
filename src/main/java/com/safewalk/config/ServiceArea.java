package com.safewalk.config;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 서비스 지역(서울시 + 경계 여유) 좌표 검증. NaN·Infinity는 모든 범위 비교가 false라 그냥 두면 검증을 통과하므로
 * 반드시 유한값인지 먼저 본다. 범위는 적재 bbox(db/climate/bbox.env: 37.42~37.70, 126.76~127.18)보다 조금 넓다.
 */
public final class ServiceArea {

    public static final double MIN_LAT = 37.40;
    public static final double MAX_LAT = 37.72;
    public static final double MIN_LNG = 126.73;
    public static final double MAX_LNG = 127.27;

    private ServiceArea() {
    }

    public static boolean contains(double lat, double lng) {
        return Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= MIN_LAT && lat <= MAX_LAT && lng >= MIN_LNG && lng <= MAX_LNG;
    }

    /** 서비스 지역 밖이거나 유한하지 않은 좌표면 400 */
    public static void require(double lat, double lng) {
        if (!contains(lat, lng)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "서비스 지역(서울) 밖의 좌표입니다");
        }
    }

    /** 유한하고 min~max 안인지. 지도 bounds처럼 서비스 지역 밖도 허용하는 값에 쓴다 */
    public static boolean inRange(double value, double min, double max) {
        return Double.isFinite(value) && value >= min && value <= max;
    }
}
