package com.safewalk.route;

import com.safewalk.config.ApiException;
import com.safewalk.config.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class RouteServiceErrorTest {

    @Test
    void overTwentyKilometersIsTooFarWithoutTouchingDb() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        RouteService service = new RouteService(jdbc, tx, Duration.ofSeconds(5));

        // 서울 남서쪽 끝 → 북동쪽 끝 (직선 약 50km)
        assertThatThrownBy(() -> service.findRoute(37.41, 126.74, 37.71, 127.26, "SAFE"))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo(ErrorCode.TOO_FAR));
        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void inputsCloserThan20mAreTooCloseWithoutTouchingDb() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        RouteService service = new RouteService(jdbc, tx, Duration.ofSeconds(5));

        // 위도 0.0001도 ≈ 11m
        assertThatThrownBy(() -> service.findRoute(37.5665, 126.9780, 37.5666, 126.9780, "SAFE"))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo(ErrorCode.TOO_CLOSE));
        verifyNoInteractions(jdbc, tx);
    }
}
