package com.safewalk.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 Tomcat에서 Cache-Control이 한 번만, 의도한 값으로 붙는지 (MockMvc는 커밋·헤더 병합 동작이 다를 수 있다).
 * DB가 필요해 local 프로필에서만 돈다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Tag("db")
@EnabledIfEnvironmentVariable(named = "SPRING_PROFILES_ACTIVE", matches = ".*local.*")
class CacheControlServerIntegrationTest {

    @LocalServerPort
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder get(String pathAndQuery) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery));
    }

    @Test
    void cacheableMapDataHasSinglePublicHeader() throws Exception {
        HttpResponse<String> res = send(get("/api/safety/summary?lat=37.5665&lng=126.978"));
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.headers().allValues("Cache-Control")).isEqualTo(List.of("public, max-age=300"));
        assertThat(res.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    }

    @Test
    void routeAndHealthAreNoStore() throws Exception {
        HttpResponse<String> route = send(get(
                "/api/route?startLat=37.5665&startLng=126.9780&endLat=37.5600&endLng=126.9700&mode=SAFE"));
        assertThat(route.statusCode()).isEqualTo(200);
        assertThat(route.headers().allValues("Cache-Control")).isEqualTo(List.of("no-store"));

        HttpResponse<String> health = send(get("/api/health"));
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.headers().allValues("Cache-Control")).isEqualTo(List.of("no-store"));
    }

    @Test
    void errorsAreNoStoreProblemDetails() throws Exception {
        HttpResponse<String> outside = send(get("/api/safety/summary?lat=35.0&lng=129.0"));
        assertThat(outside.statusCode()).isEqualTo(400);
        assertThat(outside.headers().allValues("Cache-Control")).isEqualTo(List.of("no-store"));
        assertThat(outside.body()).contains("\"code\":\"OUT_OF_SERVICE_AREA\"");

        HttpResponse<String> unknown = send(get("/api/does-not-exist"));
        assertThat(unknown.statusCode()).isEqualTo(404);
        assertThat(unknown.headers().allValues("Cache-Control")).isEqualTo(List.of("no-store"));
        assertThat(unknown.body()).contains("\"code\":\"NOT_FOUND\"");

        String big = "{\"content\":\"" + "a".repeat(RequestBodyLimitFilter.MAX_BODY_BYTES) + "\"}";
        HttpResponse<String> tooLarge = send(get("/api/reports")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(big)));
        assertThat(tooLarge.statusCode()).isEqualTo(413);
        assertThat(tooLarge.headers().firstValue("Content-Type")).hasValueSatisfying(
                ct -> assertThat(ct).startsWith("application/problem+json"));
        assertThat(tooLarge.headers().allValues("Cache-Control")).isEqualTo(List.of("no-store"));
        assertThat(tooLarge.body()).contains("\"code\":\"PAYLOAD_TOO_LARGE\"");
    }
}
