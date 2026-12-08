package com.safewalk.report.dto;

// 좌표를 Double로 받아 빠졌을 때 0.0으로 채워지지 않게 한다(빠지면 400)
public record ReportRequest(String content, Double lat, Double lng, String category, String severity) {
}
