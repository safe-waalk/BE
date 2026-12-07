package com.safewalk.config;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 모든 에러를 RFC 9457 Problem Details(application/problem+json) 한 가지 형식으로 내려준다.
 * 본문에는 항상 기계가 읽는 {@code code}({@link ErrorCode})가 들어간다.
 * - 의도한 에러: {@link ApiException}이 code를 정한다.
 * - 프레임워크가 처리하는 에러(필수 파라미터 누락, 타입 불일치, 잘못된 JSON 본문, 없는 경로 등)와
 *   code 없는 ResponseStatusException: {@link ResponseEntityExceptionHandler}가 만든 본문에 상태 코드로 code를 붙인다.
 * - DB 오류: 503, 내부 정보는 로그에만 남긴다.
 * - 그 밖의 예외: 500, 스택트레이스나 SQL이 응답에 새지 않게 한다.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(DataAccessException.class)
    public ProblemDetail handleDataAccess(DataAccessException e) {
        log.error("DB 접근 실패", e);
        return problem(ErrorCode.SERVICE_UNAVAILABLE, "데이터를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("처리되지 않은 예외", e);
        return problem(ErrorCode.INTERNAL_ERROR, "일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.");
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(
            @Nullable Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        if (body instanceof ProblemDetail problem
                && (problem.getProperties() == null || !problem.getProperties().containsKey("code"))) {
            problem.setProperty("code", ErrorCode.fromStatus(statusCode).name());
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    private static ProblemDetail problem(ErrorCode code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), detail);
        problem.setProperty("code", code.name());
        return problem;
    }
}
