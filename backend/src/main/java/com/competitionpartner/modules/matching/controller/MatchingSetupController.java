package com.competitionpartner.modules.matching.controller;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.matching.service.MatchingSetupService;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/matching-setup")
public class MatchingSetupController {
    private final MatchingSetupService service;
    public MatchingSetupController(MatchingSetupService service) { this.service = service; }

    @GetMapping
    public ApiResponse<MatchingSetupService.Summary> read(Authentication auth,
            @RequestParam String area, @Parameter(hidden = true) @RequestParam MultiValueMap<String, String> query) {
        if (query.size() != 1 || query.get("area") == null || query.get("area").size() != 1)
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请只指定一个匹配领域");
        return ApiResponse.of(service.read(Long.parseLong(auth.getName()), area));
    }
}
