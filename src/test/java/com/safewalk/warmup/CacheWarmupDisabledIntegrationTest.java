package com.safewalk.warmup;

import com.safewalk.LocalDbIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;

/** 통합 테스트 컨텍스트에서는 워밍업이 꺼져 있어 기동 직후 장거리 경로를 돌리지 않는다 */
@LocalDbIntegrationTest
class CacheWarmupDisabledIntegrationTest {

    @Autowired
    Environment environment;

    @Test
    void warmupIsDisabledInTestContext() {
        assertThat(environment.getProperty("safewalk.warmup.enabled", Boolean.class)).isFalse();
    }
}
