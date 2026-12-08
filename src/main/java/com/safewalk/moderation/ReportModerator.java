package com.safewalk.moderation;

/** 신고 본문 한 건을 검수한다. 본문은 정규식으로 개인정보를 가린 뒤에 넘어온다(좌표는 넘기지 않는다) */
public interface ReportModerator {

    /** false면 검수를 하지 않는다(기능 꺼짐) */
    boolean enabled();

    /** 모델 이름(report_moderation.model에 기록) */
    String model();

    /**
     * @param maskedContent 개인정보를 가린 신고 본문
     * @throws ModerationException 호출 실패·타임아웃·응답 형식 오류
     */
    ModerationResult moderate(String maskedContent);
}
