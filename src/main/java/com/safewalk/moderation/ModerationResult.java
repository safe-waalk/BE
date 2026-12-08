package com.safewalk.moderation;

import java.util.List;

/** LLM이 낸 검수 결과. 값은 OllamaReportModerator가 허용값인지 검사한 뒤에만 만들어진다 */
public record ModerationResult(
        String category,
        String severity,
        boolean piiFound,
        List<String> piiTypes,
        boolean abusive,
        boolean spamLikely,
        String reason) {

    public ModerationResult {
        piiTypes = piiTypes == null ? List.of() : List.copyOf(piiTypes);
    }
}
