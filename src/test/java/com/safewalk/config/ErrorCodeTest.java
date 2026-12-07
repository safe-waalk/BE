package com.safewalk.config;

import com.safewalk.climate.ClimateAlertController;
import com.safewalk.climate.ClimateLayerController;
import com.safewalk.climate.ClimateLayerQueryService;
import com.safewalk.report.ReportController;
import com.safewalk.report.ReportService;
import com.safewalk.route.RouteController;
import com.safewalk.route.RouteService;
import com.safewalk.safety.SafetyController;
import com.safewalk.safety.SafetyLayerController;
import com.safewalk.safety.SafetyLayerQueryService;
import com.safewalk.safety.SafetyQueryService;
import com.safewalk.safety.SafetyScoreController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 모든 에러 응답에 기계가 읽는 code가 실리는지 (Problem Details 형식 유지) */
@WebMvcTest({RouteController.class, SafetyController.class, SafetyScoreController.class, SafetyLayerController.class,
        ClimateLayerController.class, ClimateAlertController.class, ReportController.class})
class ErrorCodeTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RouteService routeService;
    @MockitoBean
    private SafetyQueryService safetyQueryService;
    @MockitoBean
    private SafetyLayerQueryService safetyLayerQueryService;
    @MockitoBean
    private ClimateLayerQueryService climateLayerQueryService;
    @MockitoBean
    private ReportService reportService;

    private ResultActions expectCode(MockHttpServletRequestBuilder request, int status, String code) throws Exception {
        return mockMvc.perform(request)
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.code").value(code));
    }

    private static MockHttpServletRequestBuilder route(String startLat, String startLng, String endLat, String endLng,
                                                       String mode) {
        return get("/api/route").param("startLat", startLat).param("startLng", startLng)
                .param("endLat", endLat).param("endLng", endLng).param("mode", mode);
    }

    private static MockHttpServletRequestBuilder report(String json) {
        return post("/api/reports").contentType(MediaType.APPLICATION_JSON).content(json);
    }

    // --- OUT_OF_SERVICE_AREA ---

    @Test
    void coordinatesOutsideSeoulAreOutOfServiceArea() throws Exception {
        expectCode(route("35.1", "129.0", "37.58", "127.01", "SAFE"), 400, "OUT_OF_SERVICE_AREA")
                .andExpect(jsonPath("$.instance").value("/api/route"));
        expectCode(route("NaN", "127.0", "37.58", "127.01", "SAFE"), 400, "OUT_OF_SERVICE_AREA");
        expectCode(get("/api/safety/summary").param("lat", "35.1").param("lng", "129.0"), 400, "OUT_OF_SERVICE_AREA");
        expectCode(get("/api/safety/score").param("lat", "37.5").param("lng", "130.0"), 400, "OUT_OF_SERVICE_AREA");
        expectCode(report("{\"content\":\"가로등 고장\",\"lat\":35.1,\"lng\":129.0,\"category\":\"LIGHTING\"}"),
                400, "OUT_OF_SERVICE_AREA");
    }

    // --- 경로 탐색 결과 (서비스가 던진 ApiException이 그대로 code로) ---

    @Test
    void routeServiceErrorsKeepTheirCode() throws Exception {
        when(routeService.findRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyString(), anyBoolean()))
                .thenThrow(new ApiException(ErrorCode.TOO_CLOSE, "출발지와 도착지가 너무 가깝습니다"))
                .thenThrow(new ApiException(ErrorCode.TOO_FAR, "도보 경로는 직선거리 20km 이내에서만 찾을 수 있습니다"))
                .thenThrow(new ApiException(ErrorCode.ROUTE_NOT_FOUND, "경로 탐색 가능 구역이 아닙니다"));

        MockHttpServletRequestBuilder valid = route("37.5665", "126.978", "37.56", "126.97", "SAFE");
        expectCode(valid, 400, "TOO_CLOSE").andExpect(jsonPath("$.detail").value("출발지와 도착지가 너무 가깝습니다"));
        expectCode(valid, 400, "TOO_FAR");
        expectCode(valid, 404, "ROUTE_NOT_FOUND");
    }

    // --- INVALID_REQUEST ---

    @Test
    void invalidRouteParametersAreInvalidRequest() throws Exception {
        expectCode(route("37.5665", "126.978", "37.56", "126.97", "FAST"), 400, "INVALID_REQUEST");
        expectCode(route("37.5665", "126.978", "37.56", "126.97", "SAFE").param("alert", "SNOW"), 400, "INVALID_REQUEST");
        expectCode(get("/api/route").param("startLat", "37.5665"), 400, "INVALID_REQUEST");
        expectCode(route("abc", "126.978", "37.56", "126.97", "SAFE"), 400, "INVALID_REQUEST");
    }

    @Test
    void invalidBoundsAreInvalidRequest() throws Exception {
        expectCode(get("/api/safety/layers").param("swLat", "37.50").param("swLng", "126.90")
                .param("neLat", "37.60").param("neLng", "127.00").param("layers", "cctv"), 400, "INVALID_REQUEST");
        expectCode(get("/api/safety/layers").param("swLat", "37.56").param("swLng", "126.97")
                .param("neLat", "37.57").param("neLng", "126.98").param("layers", "unknown"), 400, "INVALID_REQUEST");
        expectCode(get("/api/climate/shelters").param("swLat", "37.57").param("swLng", "126.97")
                .param("neLat", "37.56").param("neLng", "126.98"), 400, "INVALID_REQUEST");
        expectCode(get("/api/climate/flood-zones").param("swLat", "91").param("swLng", "126.97")
                .param("neLat", "37.57").param("neLng", "126.98"), 400, "INVALID_REQUEST");
    }

    @Test
    void invalidAlertScenarioIsInvalidRequest() throws Exception {
        expectCode(get("/api/climate/alert").param("scenario", "WRONG"), 400, "INVALID_REQUEST");
        expectCode(get("/api/climate/alert"), 400, "INVALID_REQUEST");
    }

    @Test
    void invalidReportBodyIsInvalidRequest() throws Exception {
        expectCode(report("{\"content\":\"\",\"lat\":37.5,\"lng\":127.0,\"category\":\"LIGHTING\"}"), 400, "INVALID_REQUEST");
        expectCode(report("{\"content\":\"가로등 고장\",\"category\":\"LIGHTING\"}"), 400, "INVALID_REQUEST");
        expectCode(report("{\"content\":\"가로등 고장\",\"lat\":37.5,\"lng\":127.0,\"category\":\"NOPE\"}"), 400, "INVALID_REQUEST");
        expectCode(report("{not json"), 400, "INVALID_REQUEST");
    }

    // --- 프레임워크 에러 ---

    @Test
    void unknownPathIsNotFound() throws Exception {
        expectCode(get("/api/does-not-exist"), 404, "NOT_FOUND");
    }

    @Test
    void wrongMethodIsMethodNotAllowed() throws Exception {
        expectCode(delete("/api/reports"), 405, "METHOD_NOT_ALLOWED");
    }

    @Test
    void wrongContentTypeIsUnsupportedMediaType() throws Exception {
        expectCode(post("/api/reports").contentType(MediaType.TEXT_PLAIN).content("hello"), 415, "UNSUPPORTED_MEDIA_TYPE");
    }
}
