package com.safewalk.report;

import com.safewalk.report.dto.ReportRequest;
import com.safewalk.report.dto.ReportResponse;
import com.safewalk.config.ServiceArea;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

@RestController
public class ReportController {

    private static final Set<String> VALID_CATEGORIES = Set.of(
            "LIGHTING", "CCTV", "SUSPICIOUS_AREA", "ROAD_ENVIRONMENT",
            "CRIME_RISK", "NOISE_GROUP", "WOMEN_SAFETY", "FALSE_REPORT",
            "PRIVACY_RISK", "ETC"
    );
    static final int MAX_CONTENT_LENGTH = 500;
    private static final Set<String> VALID_SEVERITIES = Set.of("HIGH", "MEDIUM", "LOW");

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @PostMapping("/api/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public ReportResponse createReport(@RequestBody ReportRequest request) {
        String content = sanitize(request.content());
        if (content.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "content must not be blank");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "content must be at most " + MAX_CONTENT_LENGTH + " characters");
        }
        if (request.lat() == null || request.lng() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "lat and lng are required");
        }
        ServiceArea.require(request.lat(), request.lng());
        if (request.category() == null || !VALID_CATEGORIES.contains(request.category())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid category");
        }
        if (request.severity() != null && !VALID_SEVERITIES.contains(request.severity())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "severity must be HIGH, MEDIUM, or LOW");
        }
        return reportService.save(new ReportRequest(content, request.lat(), request.lng(), request.category(), request.severity()));
    }

    /** 앞뒤 공백을 지우고 줄바꿈·탭을 뺀 제어문자를 없앤다(검토 화면·로그 오염 방지) */
    static String sanitize(String content) {
        if (content == null) {
            return "";
        }
        return content.replaceAll("[\\p{Cc}&&[^\\n\\t]]", "").strip();
    }

    /** 공개 조회는 검토를 마친(APPROVED) 신고만, 최근 순으로 최대 100건. 검토 전 원문은 내보내지 않는다. */
    @GetMapping("/api/reports")
    public List<ReportResponse> listReports() {
        return reportService.findApproved();
    }
}
