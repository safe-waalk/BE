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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({ReportController.class, ClimateAlertController.class})
@TestPropertySource(properties = {"safewalk.rate-limit.enabled=true", "safewalk.rate-limit.report-per-minute=2"})
class RateLimitTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReportService reportService;

    private void postReport(String ip, int expectedStatus) throws Exception {
        mockMvc.perform(post("/api/reports").with(r -> { r.setRemoteAddr(ip); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"가로등 고장\",\"lat\":37.5,\"lng\":127.0,\"category\":\"LIGHTING\"}"))
                .andExpect(status().is(expectedStatus));
    }

    @Test
    void reportsOverLimitGet429WithRetryAfterPerIp() throws Exception {
        postReport("10.0.0.1", 201);
        postReport("10.0.0.1", 201);
        mockMvc.perform(post("/api/reports").with(r -> { r.setRemoteAddr("10.0.0.1"); return r; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"가로등 고장\",\"lat\":37.5,\"lng\":127.0,\"category\":\"LIGHTING\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        // 다른 IP는 영향 없음
        postReport("10.0.0.2", 201);
    }

    @Test
    void securityHeadersAreSet() throws Exception {
        mockMvc.perform(get("/api/climate/alert").param("scenario", "NONE"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"));
    }
}
