package com.safewalk.config;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/**
 * 에러 응답(Problem Details)의 {@code code} 값. FE는 detail 문구 대신 이 값으로 분기한다.
 * 값의 이름은 API 계약이므로 바꾸지 않는다(새 코드는 추가만).
 */
public enum ErrorCode {

    /** 좌표가 서비스 지역(서울) 밖이거나 유한하지 않다 */
    OUT_OF_SERVICE_AREA(HttpStatus.BAD_REQUEST),
    /** 출발지와 도착지가 같은 꼭짓점으로 스냅될 만큼 가깝다 */
    TOO_CLOSE(HttpStatus.BAD_REQUEST),
    /** 출발·도착 직선거리가 도보 경로 상한(20km)을 넘는다 */
    TOO_FAR(HttpStatus.BAD_REQUEST),
    /** 경로 탐색 가능 구역이 아니거나 두 지점 사이 길이 없다 */
    ROUTE_NOT_FOUND(HttpStatus.NOT_FOUND),
    /** 그 밖의 잘못된 요청(파라미터 누락·형식 오류·허용되지 않은 값·잘못된 본문) */
    INVALID_REQUEST(HttpStatus.BAD_REQUEST),
    /** 없는 경로 */
    NOT_FOUND(HttpStatus.NOT_FOUND),
    /** 지원하지 않는 HTTP 메서드 */
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED),
    /** 요청 본문이 상한(16KB)을 넘는다 */
    PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE),
    /** 지원하지 않는 Content-Type */
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    /** IP별 요청 한도 초과 */
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS),
    /** DB 쿼리가 시간 상한(statement_timeout 등)을 넘겨 중단됨 */
    QUERY_TIMEOUT(HttpStatus.SERVICE_UNAVAILABLE),
    /** DB 접근 실패 등 일시적으로 처리할 수 없음 */
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    /** 처리되지 않은 서버 오류 */
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }

    /** 코드를 지정하지 않은 예외(프레임워크 예외, 일반 ResponseStatusException)는 상태 코드로 정한다 */
    public static ErrorCode fromStatus(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            case 413 -> PAYLOAD_TOO_LARGE;
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            case 429 -> RATE_LIMITED;
            case 503 -> SERVICE_UNAVAILABLE;
            default -> status.is5xxServerError() ? INTERNAL_ERROR : INVALID_REQUEST;
        };
    }
}
