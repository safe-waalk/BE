package com.safewalk.config;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.Set;

/**
 * 응답 Cache-Control을 정하는 유일한 곳. 본문을 쓰기 직전에 최종 상태 코드를 보고 정한다.
 * <ul>
 *   <li>에러(4xx·5xx, Problem Details): 항상 {@code no-store}</li>
 *   <li>좌표·bounds만으로 결과가 정해지는 공개 지도 데이터 GET: {@code public, max-age=300}</li>
 *   <li>그 밖(경로, 신고, 헬스체크, 경보): {@code no-store}</li>
 * </ul>
 * 컨트롤러가 성공 응답에 Cache-Control을 직접 넣었으면 그 값을 존중한다.
 * DispatcherServlet 바깥에서 쓰는 에러(본문 상한 413)는 {@link ProblemResponses}가 no-store를 붙인다.
 */
@ControllerAdvice
public class CacheControlAdvice implements ResponseBodyAdvice<Object> {

    static final String NO_STORE = "no-store";
    static final String PUBLIC_5_MIN = "public, max-age=300";

    /** 같은 요청이면 같은 응답(적재 데이터가 바뀌기 전까지)인 공개 GET 경로 */
    static final Set<String> CACHEABLE_PATHS = Set.of(
            "/api/safety/summary",
            "/api/safety/score",
            "/api/safety/layers",
            "/api/climate/shelters",
            "/api/climate/flood-zones");

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        int status = response instanceof ServletServerHttpResponse servlet ? servlet.getServletResponse().getStatus() : 200;
        boolean error = status >= 400 || body instanceof ProblemDetail;
        if (error) {
            response.getHeaders().setCacheControl(NO_STORE);
        } else if (response.getHeaders().getCacheControl() == null) {
            response.getHeaders().setCacheControl(decide(request.getMethod(), request.getURI().getPath()));
        }
        return body;
    }

    /** 성공 응답의 Cache-Control */
    static String decide(HttpMethod method, String path) {
        boolean read = HttpMethod.GET.equals(method) || HttpMethod.HEAD.equals(method);
        return read && CACHEABLE_PATHS.contains(path) ? PUBLIC_5_MIN : NO_STORE;
    }
}
