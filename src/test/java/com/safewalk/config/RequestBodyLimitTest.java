package com.safewalk.config;

import com.safewalk.report.ReportController;
import com.safewalk.report.ReportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReportController.class)
class RequestBodyLimitTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReportService reportService;

    @Test
    void oversizedBodyIsRejectedWith413ProblemDetail() throws Exception {
        String big = "{\"content\":\"" + "a".repeat(RequestBodyLimitFilter.MAX_BODY_BYTES) + "\",\"lat\":37.5,\"lng\":127.0}";
        mockMvc.perform(post("/api/reports").contentType(MediaType.APPLICATION_JSON).content(big))
                .andExpect(status().isContentTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.title").value("Content Too Large"))
                .andExpect(jsonPath("$.instance").value("/api/reports"))
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void quoteEscapesJsonSpecialCharacters() {
        char bs = 92;
        String input = "a" + '"' + "b" + bs + "c" + (char) 10 + "<";
        String expected = "" + '"' + "a" + bs + '"' + "b" + bs + bs + "c" + bs + "u000a" + bs + "u003c" + '"';
        assertThat(ProblemResponses.quote(input)).isEqualTo(expected);
    }
}
