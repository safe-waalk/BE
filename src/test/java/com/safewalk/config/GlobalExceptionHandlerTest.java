package com.safewalk.config;

import com.safewalk.climate.ClimateAlertController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {ClimateAlertController.class, GlobalExceptionHandlerTest.FailingController.class})
@Import(GlobalExceptionHandlerTest.FailingController.class)
class GlobalExceptionHandlerTest {

    @RestController
    static class FailingController {
        @GetMapping("/test/db-failure")
        String dbFailure() {
            throw new DataAccessResourceFailureException("connection refused: secret-host:5432");
        }

        @GetMapping("/test/unexpected")
        String unexpected() {
            throw new IllegalStateException("internal detail");
        }

        @GetMapping("/test/query-timeout")
        String queryTimeout() {
            throw new QueryTimeoutException("pgr_dijkstra on secret-host timed out");
        }

        @GetMapping("/test/query-canceled")
        String queryCanceled() {
            // 드라이버가 SQLState 57014를 다른 DataAccessException으로 감싸 올리는 경우
            throw new UncategorizedSQLException("route", "SELECT secret_sql",
                    new SQLException("canceling statement due to statement timeout", "57014"));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void queryTimeoutReturns503QueryTimeoutWithoutInternalDetails() throws Exception {
        for (String path : new String[]{"/test/query-timeout", "/test/query-canceled"}) {
            mockMvc.perform(get(path))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(503))
                    .andExpect(jsonPath("$.code").value("QUERY_TIMEOUT"))
                    .andExpect(jsonPath("$.detail").value(containsString("오래 걸려")))
                    .andExpect(content().string(not(containsString("secret"))));
        }
    }

    @Test
    void otherSqlErrorIsNotQueryTimeout() {
        assertThat(GlobalExceptionHandler.isQueryTimeout(new UncategorizedSQLException("x", "y",
                new SQLException("syntax error", "42601")))).isFalse();
    }

    @Test
    void responseStatusExceptionBecomesProblemDetailWithReason() throws Exception {
        mockMvc.perform(get("/api/climate/alert").param("scenario", "WRONG"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(containsString("scenario")))
                .andExpect(jsonPath("$.instance").value("/api/climate/alert"))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void missingParameterBecomesProblemDetail() throws Exception {
        mockMvc.perform(get("/api/climate/alert"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(containsString("scenario")));
    }

    @Test
    void dbFailureReturns503WithoutInternalDetails() throws Exception {
        mockMvc.perform(get("/test/db-failure"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(content().string(not(containsString("secret-host"))));
    }

    @Test
    void unexpectedExceptionReturns500WithoutInternalDetails() throws Exception {
        mockMvc.perform(get("/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("internal detail"))));
    }
}
