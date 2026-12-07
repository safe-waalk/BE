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
            @RequestParam String mode) {

        ServiceArea.require(startLat, startLng);
        ServiceArea.require(endLat, endLng);
        if (!RouteMode.isSupported(mode)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "mode는 SAFE, SHORTEST, HEAT, RAIN 중 하나여야 합니다");
        }

        return routeService.findRoute(startLat, startLng, endLat, endLng, mode);
    }
}
