package com.safewalk.safety;

import com.safewalk.safety.dto.SafetySummaryResponse;
import com.safewalk.config.ServiceArea;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class SafetyController {

    private final SafetyQueryService safetyQueryService;

    public SafetyController(SafetyQueryService safetyQueryService) {
        this.safetyQueryService = safetyQueryService;
    }

    @GetMapping("/api/safety/summary")
    public SafetySummaryResponse getSummary(@RequestParam double lat, @RequestParam double lng) {
        ServiceArea.require(lat, lng);
        return safetyQueryService.getSummary(lat, lng);
    }
}
