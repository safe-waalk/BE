package com.safewalk.moderation;

/** 기능 꺼짐(safewalk.moderation.enabled=false). 외부 호출을 하지 않는다 */
public class NoopReportModerator implements ReportModerator {

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public String model() {
        return "none";
    }

    @Override
    public ModerationResult moderate(String maskedContent) {
        throw new IllegalStateException("신고 검수가 꺼져 있다");
    }
}
