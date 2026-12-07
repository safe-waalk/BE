package com.safewalk;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 실제 DB(PostGIS + pgRouting)에 붙는 통합 테스트.
 *
 * <p>SPRING_PROFILES_ACTIVE에 local이 있을 때만 돈다(로컬 Docker DB 또는 CI의 서비스 컨테이너).
 * 프로필 없이 ./gradlew test를 돌리면 기본 설정(.env의 Supabase)으로 붙어 운영 DB에 테스트 신고가 쌓이므로,
 * 그 경우에는 아예 실행하지 않는다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@Tag("db")
@EnabledIfEnvironmentVariable(named = "SPRING_PROFILES_ACTIVE", matches = ".*local.*")
public @interface LocalDbIntegrationTest {
}
