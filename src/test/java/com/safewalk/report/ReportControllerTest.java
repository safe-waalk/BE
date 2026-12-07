package com.safewalk.report;

import com.safewalk.report.dto.ReportResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReportController.class)
class ReportControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReportService reportService;

    @Test
    void blankContentReturns400() throws Exception {
        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content":"","lat":37.5,"lng":127.0}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void tooLongContentReturns400() throws Exception {
        String content = "가".repeat(ReportController.MAX_CONTENT_LENGTH + 1);
        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + content + "\",\"lat\":37.5,\"lng\":127.0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingCoordinatesReturn400() throws Exception {
        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"가로등\",\"category\":\"LIGHTING\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void outsideSeoulOrMissingCategoryReturns400() throws Exception {
        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"가로등\",\"lat\":35.1,\"lng\":129.0,\"category\":\"LIGHTING\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"가로등\",\"lat\":37.5,\"lng\":127.0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sanitizeRemovesControlCharsButKeepsNewlines() {
        org.assertj.core.api.Assertions.assertThat(ReportController.sanitize("  가로등\u0000\u001b 꺼짐\n둘째 줄  "))
                .isEqualTo("가로등 꺼짐\n둘째 줄");
    }

    @Test
    void latOutOfRangeReturns400() throws Exception {
        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content":"test","lat":91.0,"lng":127.0}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void lngOutOfRangeReturns400() throws Exception {
        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content":"test","lat":37.5,"lng":181.0}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidCategoryReturns400() throws Exception {
        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content":"test","lat":37.5,"lng":127.0,"category":"BLAH"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidSeverityReturns400() throws Exception {
        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content":"test","lat":37.5,"lng":127.0,"severity":"CRITICAL"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void validPostReturns201WithBody() throws Exception {
        when(reportService.save(any())).thenReturn(new ReportResponse(
                1L, "골목 가로등 없음", "LIGHTING", "HIGH", "PENDING",
                37.5665, 126.9780, LocalDateTime.of(2026, 7, 19, 12, 0)));

        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content":"골목 가로등 없음","lat":37.5665,"lng":126.9780,"category":"LIGHTING","severity":"HIGH"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.category").value("LIGHTING"))
                .andExpect(jsonPath("$.severity").value("HIGH"));
    }

    @Test
    void getReportsReturns200WithList() throws Exception {
        when(reportService.findApproved()).thenReturn(List.of(
                new ReportResponse(1L, "테스트 신고", "LIGHTING", "HIGH", "PENDING",
                        37.5, 127.0, LocalDateTime.of(2026, 7, 19, 12, 0))
        ));
        mockMvc.perform(get("/api/reports"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].category").value("LIGHTING"));
    }
}
