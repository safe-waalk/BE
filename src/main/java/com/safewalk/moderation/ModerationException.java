package com.safewalk.moderation;

/** LLM 호출 실패·타임아웃·응답 형식 오류. 메시지에 신고 원문이나 모델 응답 원문을 넣지 않는다 */
public class ModerationException extends RuntimeException {

    public ModerationException(String message) {
        super(message);
    }

    public ModerationException(String message, Throwable cause) {
        super(message, cause);
    }
}
