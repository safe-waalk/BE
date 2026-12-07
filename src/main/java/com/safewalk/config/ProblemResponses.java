package com.safewalk.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * DispatcherServlet 바깥(서블릿 필터)에서 바로 에러를 써야 할 때 쓰는 Problem Details 응답.
 * {@code response.sendError}는 컨테이너 에러 페이지(/error)로 넘어가 형식이 달라지므로 쓰지 않는다.
 * 형식은 {@link GlobalExceptionHandler}가 내려주는 본문과 같다.
 */
final class ProblemResponses {

    private static final char BACKSLASH = 92;

    private ProblemResponses() {
    }

    static void write(HttpServletRequest request, HttpServletResponse response, ErrorCode code, String detail)
            throws IOException {
        response.resetBuffer();
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Cache-Control", CacheControlAdvice.NO_STORE);
        String json = "{\"type\":\"about:blank\""
                + ",\"title\":" + quote(code.status().getReasonPhrase())
                + ",\"status\":" + code.status().value()
                + ",\"detail\":" + quote(detail)
                + ",\"instance\":" + quote(request.getRequestURI())
                + ",\"code\":" + quote(code.name())
                + "}";
        response.getWriter().write(json);
        response.flushBuffer();
    }

    /** JSON 문자열 리터럴로 이스케이프. 따옴표·역슬래시는 앞에 역슬래시, 제어문자와 HTML 특수문자는 유니코드 이스케이프 */
    static String quote(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == BACKSLASH) {
                sb.append(BACKSLASH).append(c);
            } else if (c < 0x20 || c == '<' || c == '>' || c == '&' || c == 0x2028 || c == 0x2029) {
                sb.append(BACKSLASH).append('u').append(String.format("%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
