package com.safewalk.config;

import org.springframework.web.server.ResponseStatusException;

/**
 * 의도한 에러. 상태 코드는 {@link ErrorCode}가 정하고, 응답 본문(Problem Details)에 {@code code}가 실린다.
 * detail에는 사용자에게 보여도 되는 사유만 넣는다.
 */
public class ApiException extends ResponseStatusException {

    private final ErrorCode code;

    public ApiException(ErrorCode code, String detail) {
        super(code.status(), detail);
        this.code = code;
        getBody().setProperty("code", code.name());
    }

    public ErrorCode getCode() {
        return code;
    }
}
