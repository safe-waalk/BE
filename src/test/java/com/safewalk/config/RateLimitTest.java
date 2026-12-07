package com.safewalk.config;

import com.safewalk.climate.ClimateAlertController;
import com.safewalk.report.ReportController;
import com.safewalk.report.ReportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({ReportController.class, ClimateAlertController.class})
@TestPropertySource(properties = {"safewalk.rate-limit.enabled=true",
        "safewalk.rate-limit.report-per-minute=2", "safewalk.rate-limit.map-per-minute=4"})
class RateLimitTest {

    private static final String REPORT_JSON =
            "{\"content\":\"가로등 고장\",\"lat\":37.5,\"lng\":127.0,\"category\":\"LIGHTING\"}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReportService reportService;

    private ResultActions postReport(String ip) throws Exception {
        return mockMvc.perform(post("/api/reports").with(r -> { r.setRemoteAddr(ip); return r; })
                .contentType(MediaType.APPLICATION_JSON).content(REPORT_JSON));
    }

    private ResultActions getReports(String ip) throws Exception {
        return mockMvc.perform(get("/api/reports").with(r -> { r.setRemoteAddr(ip); return r; }));
    }

    @Test
    void reportsOverLimitGet429WithRetryAfterPerIp() throws Exception {
        postReport("10.0.0.1").andExpect(status().isCreated());
        postReport("10.0.0.1").andExpect(status().isCreated());
        postReport("10.0.0.1")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        // 다른 IP는 영향 없음
        postReport("10.0.0.2").andExpect(status().isCreated());
    }

    @Test
    void listingReportsUsesMapLimitNotPostLimit() throws Exception {
        // 신고 등록 한도(2)를 다 써도 공개 목록 조회는 막히지 않는다
        postReport("10.0.1.1").andExpect(status().isCreated());
        postReport("10.0.1.1").andExpect(status().isCreated());
        postReport("10.0.1.1").andExpect(status().isTooManyRequests());
        for (int i = 0; i < 4; i++) {
            getReports("10.0.1.1").andExpect(status().isOk());
        }
        // 목록 조회는 지도 조회 한도(4)를 쓴다
        getReports("10.0.1.1")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void listingReportsDoesNotConsumePostLimit() throws Exception {
        for (int i = 0; i < 4; i++) {
            getReports("10.0.2.1").andExpect(status().isOk());
        }
        postReport("10.0.2.1").andExpect(status().isCreated());
        postReport("10.0.2.1").andExpect(status().isCreated());
    }

    @Test
    void mapLimitIsSharedAcrossMapEndpoints() throws Exception {
        for (int i = 0; i < 2; i++) {
            getReports("10.0.3.1").andExpect(status().isOk());
            mockMvc.perform(get("/api/climate/alert").param("scenario", "NONE")
                            .with(r -> { r.setRemoteAddr("10.0.3.1"); return r; }))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/climate/alert").param("scenario", "NONE")
                        .with(r -> { r.setRemoteAddr("10.0.3.1"); return r; }))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void securityHeadersAreSet() throws Exception {
        mockMvc.perform(get("/api/climate/alert").param("scenario", "NONE").with(r -> { r.setRemoteAddr("10.0.9.9"); return r; }))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"));
    }
}
