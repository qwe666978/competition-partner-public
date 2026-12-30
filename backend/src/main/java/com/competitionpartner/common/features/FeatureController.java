package com.competitionpartner.common.features;

import com.competitionpartner.common.ApiResponse;
import org.springframework.web.bind.annotation.*;

@RestController
public class FeatureController {
    private final EsportsAvailability esports;
    public FeatureController(EsportsAvailability esports) {
        this.esports = esports;
    }
    public record Features(boolean esportsEnabled) {}
    @GetMapping("/api/v1/features")
    public ApiResponse<Features> read() { return ApiResponse.of(new Features(esports.enabled())); }
}
