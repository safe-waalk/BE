package com.safewalk.route;

import com.safewalk.LocalDbIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@LocalDbIntegrationTest
class RouteStatementTimeoutIntegrationTest {

    // 서울시청 근처 두 좌표
    private static final double START_LAT = 37.5665;
    private static final double START_LNG = 126.9780;
    private static final double END_LAT = 37.5600;
    private static final double END_LNG = 126.9700;

    @Autowired
    private RouteService routeService;

    @Autowired
    private NamedParameterJdbcTemplate namedJdbcTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private DataSource dataSource;

    @Test
    void routeStillWorksWithTheRouteTimeout() {
        assertThat(routeService.findRoute(START_LAT, START_LNG, END_LAT, END_LNG, "SAFE").coordinates()).isNotEmpty();
    }

    @Test
    void routeTimeoutIsTransactionLocal() throws Exception {
        String before = jdbcTemplate.queryForObject("SHOW statement_timeout", String.class);

        routeService.findRoute(START_LAT, START_LNG, END_LAT, END_LNG, "SHORTEST");

        // 풀의 연결 여러 개를 동시에 잡아도 경로 전용 값이 남아 있지 않아야 한다
        assertThat(jdbcTemplate.queryForObject("SHOW statement_timeout", String.class)).isEqualTo(before);
        Connection[] connections = new Connection[5];
        try {
            for (int i = 0; i < connections.length; i++) {
                connections[i] = dataSource.getConnection();
                try (Statement st = connections[i].createStatement();
                     ResultSet rs = st.executeQuery("SHOW statement_timeout")) {
                    rs.next();
                    assertThat(rs.getString(1)).isEqualTo(before);
                }
            }
        } finally {
            for (Connection c : connections) {
                if (c != null) {
                    c.close();
                }
            }
        }
    }

    @Test
    void exceedingTheRouteTimeoutPropagatesQueryCanceled() {
        RouteService impatient = new RouteService(namedJdbcTemplate, transactionManager, Duration.ofMillis(1),
                Clock.systemUTC());

        // 서울시청 → 한성대입구(CI 픽스처 범위 안). 전역 처리기(GlobalExceptionHandler)가 503 QUERY_TIMEOUT으로 바꾸는 예외 그대로 올라와야 한다
        assertThatThrownBy(() -> impatient.findRoute(37.5665, 126.9780, 37.5884, 127.0062, "SAFE"))
                .satisfies(e -> assertThat(isQueryCanceled(e)).as("QueryTimeoutException 또는 SQLState 57014").isTrue());
        // 시간 초과 뒤에도 다른 쿼리는 전역 설정으로 정상 동작
        assertThat(jdbcTemplate.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
    }

    private static boolean isQueryCanceled(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof QueryTimeoutException || (t instanceof SQLException sql && "57014".equals(sql.getSQLState()))) {
                return true;
            }
        }
        return false;
    }
}
