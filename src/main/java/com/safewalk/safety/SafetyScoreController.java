package com.safewalk.safety;

import com.safewalk.safety.dto.SafetyScoreResponse;
import com.safewalk.config.ServiceArea;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class SafetyScoreController {

    private final SafetyQueryService safetyQueryService;
    private final SafetyScoreCalculator safetyScoreCalculator = new SafetyScoreCalculator();

    public SafetyScoreController(SafetyQueryService safetyQueryService) {
        this.safetyQueryService = safetyQueryService;
    }

    @GetMapping("/api/safety/score")
    public SafetyScoreResponse getScore(@RequestParam double lat, @RequestParam double lng) {
        ServiceArea.require(lat, lng);
        return safetyScoreCalculator.calculate(safetyQueryService.getScoreFeatures(lat, lng));
    }
}
