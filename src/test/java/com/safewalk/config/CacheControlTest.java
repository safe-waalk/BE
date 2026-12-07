package com.safewalk.config;

import com.safewalk.HealthController;
import com.safewalk.climate.ClimateAlertController;
import com.safewalk.climate.ClimateLayerController;
import com.safewalk.climate.ClimateLayerQueryService;
import com.safewalk.climate.dto.FloodZoneListResponse;
import com.safewalk.climate.dto.ShelterListResponse;
import com.safewalk.report.ReportController;
import com.safewalk.report.ReportService;
import com.safewalk.route.RouteController;
import com.safewalk.route.RouteService;
import com.safewalk.route.dto.Coordinate;
import com.safewalk.route.dto.RouteResponse;
import com.safewalk.safety.SafetyController;
import com.safewalk.safety.SafetyLayerController;
import com.safewalk.safety.SafetyLayerQueryService;
import com.safewalk.safety.SafetyQueryService;
import com.safewalk.safety.SafetyScoreController;
import com.safewalk.safety.dto.SafetyFeatures;
import com.safewalk.safety.dto.CrimeZoneSummary;
import com.safewalk.safety.dto.InfraSummary;
import com.safewalk.safety.dto.SafetyLayerResponse;
import com.safewalk.safety.dto.SafetySummaryResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({RouteController.class, SafetyController.class, SafetyScoreController.class, SafetyLayerController.class,
        ClimateLayerController.class, ClimateAlertController.class, ReportController.class, HealthController.class})
class CacheControlTest {

    private static final String PUBLIC = "public, max-age=300";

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
    @MockitoBean
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void stubServices() {
        // 안전 점수 API는 시설 원자료(SafetyFeatures)로 점수를 계산한다
        when(safetyQueryService.getScoreFeatures(anyDouble(), anyDouble()))
                .thenReturn(new SafetyFeatures(0, 300, 0, 300, 300, 0, 500, 100));
        when(safetyQueryService.getSummary(anyDouble(), anyDouble())).thenReturn(new SafetySummaryResponse(
                new InfraSummary(1, 10.0), new InfraSummary(2, 20.0), new InfraSummary(0, null),
                new CrimeZoneSummary(0, null, null)));
        when(safetyLayerQueryService.getLayers(anyDouble(), anyDouble(), anyDouble(), anyDouble(), any()))
                .thenReturn(new SafetyLayerResponse(List.of(), null, null, null));
        when(climateLayerQueryService.getShelters(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(new ShelterListResponse(List.of()));
        when(climateLayerQueryService.getFloodZones(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(new FloodZoneListResponse(List.of()));
        when(routeService.findRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyString(), anyBoolean()))
                .thenReturn(new RouteResponse(List.of(new Coordinate(37.5665, 126.978)), 10.0, 80));
        when(reportService.findApproved()).thenReturn(List.of());
        when(jdbcTemplate.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
    }

    private void expectCacheControl(MockHttpServletRequestBuilder request, int status, String cacheControl)
            throws Exception {
        String actual = mockMvc.perform(request)
                .andExpect(status().is(status))
                .andExpect(header().string("Cache-Control", cacheControl))
                .andReturn().getResponse().getHeaders("Cache-Control").toString();
        // 필터와 advice가 겹쳐 헤더가 두 번 붙지 않는다
        assertThat(actual).isEqualTo("[" + cacheControl + "]");
    }

    private static MockHttpServletRequestBuilder bounds(String path) {
        return get(path).param("swLat", "37.56").param("swLng", "126.97")
                .param("neLat", "37.57").param("neLng", "126.98");
    }

    @Test
    void publicMapDataIsCacheableForFiveMinutes() throws Exception {
        expectCacheControl(bounds("/api/safety/layers").param("layers", "cctv"), 200, PUBLIC);
        expectCacheControl(bounds("/api/climate/shelters"), 200, PUBLIC);
        expectCacheControl(bounds("/api/climate/flood-zones"), 200, PUBLIC);
        expectCacheControl(get("/api/safety/summary").param("lat", "37.5665").param("lng", "126.978"), 200, PUBLIC);
        expectCacheControl(get("/api/safety/score").param("lat", "37.5665").param("lng", "126.978"), 200, PUBLIC);
    }

    @Test
    void personalOrVolatileResponsesAreNotStored() throws Exception {
        expectCacheControl(get("/api/route").param("startLat", "37.5665").param("startLng", "126.978")
                .param("endLat", "37.56").param("endLng", "126.97").param("mode", "SAFE"), 200, "no-store");
        expectCacheControl(get("/api/reports"), 200, "no-store");
        expectCacheControl(post("/api/reports").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"가로등 고장\",\"lat\":37.5,\"lng\":127.0,\"category\":\"LIGHTING\"}"), 201, "no-store");
        expectCacheControl(get("/api/health"), 200, "no-store");
        expectCacheControl(get("/api/health/db"), 200, "no-store");
        expectCacheControl(get("/api/climate/alert").param("scenario", "HEAT"), 200, "no-store");
    }

    @Test
    void errorsOnCacheablePathsAreNotStored() throws Exception {
        expectCacheControl(get("/api/safety/summary").param("lat", "35.0").param("lng", "129.0"), 400, "no-store");
        expectCacheControl(bounds("/api/safety/layers").param("layers", "nope"), 400, "no-store");
        expectCacheControl(get("/api/climate/shelters"), 400, "no-store");
        when(climateLayerQueryService.getFloodZones(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenThrow(new DataAccessResourceFailureException("down"));
        expectCacheControl(bounds("/api/climate/flood-zones"), 503, "no-store");
        expectCacheControl(get("/api/does-not-exist"), 404, "no-store");
    }

    @Test
    void oversizedBodyErrorIsNotStored() throws Exception {
        String big = "{\"content\":\"" + "a".repeat(RequestBodyLimitFilter.MAX_BODY_BYTES) + "\"}";
        expectCacheControl(post("/api/reports").contentType(MediaType.APPLICATION_JSON).content(big), 413, "no-store");
    }

    @Test
    void securityHeadersStillApplyToCacheableResponses() throws Exception {
        mockMvc.perform(get("/api/safety/summary").param("lat", "37.5665").param("lng", "126.978"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"));
    }

    @Test
    void decideOnlyCachesReadsOfListedPaths() {
        assertThat(CacheControlAdvice.decide(org.springframework.http.HttpMethod.POST, "/api/safety/summary"))
                .isEqualTo("no-store");
        assertThat(CacheControlAdvice.decide(org.springframework.http.HttpMethod.HEAD, "/api/climate/shelters"))
                .isEqualTo(PUBLIC);
    }
}
