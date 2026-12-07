package com.safewalk.route;

import com.safewalk.route.dto.RouteResponse;
import com.safewalk.config.ServiceArea;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/route")
public class RouteController {

    private static final java.util.Set<String> ALERTS = java.util.Set.of("NONE", "HEAT", "RAIN");

    private final RouteService routeService;

    public RouteController(RouteService routeService) {
        this.routeService = routeService;
    }

    @GetMapping
    public RouteResponse getRoute(
            @RequestParam double startLat,
            @RequestParam double startLng,
            @RequestParam double endLat,
            @RequestParam double endLng,
            @RequestParam String mode,
            @RequestParam(defaultValue = "NONE") String alert) {

        ServiceArea.require(startLat, startLng);
        ServiceArea.require(endLat, endLng);
        if (!RouteMode.isSupported(mode)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "mode는 SAFE, SHORTEST, HEAT, RAIN 중 하나여야 합니다");
        }

        if (!ALERTS.contains(alert)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "alert는 NONE, HEAT, RAIN 중 하나여야 합니다");
        }

        // 호우 경보 중이면 안전 경로도 침수 흔적 구역을 피한다
        return routeService.findRoute(startLat, startLng, endLat, endLng, mode, "RAIN".equals(alert));
    }
}
