package com.competitionpartner.modules.resume.controller;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.resume.dto.EvidenceDecisionDtos.*;
import com.competitionpartner.modules.resume.service.EvidenceDecisionService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/evidence-review-tasks")
public class EvidenceDecisionController {
    private final EvidenceDecisionService service;
    public EvidenceDecisionController(EvidenceDecisionService service) { this.service = service; }

    @PostMapping("/{id}/decision")
    public ApiResponse<Receipt> decide(Authentication auth, @PathVariable String id,
        @RequestHeader(value = "Idempotency-Key", required = false) String key,
        @RequestBody Decide input, @RequestParam MultiValueMap<String, String> query) {
        if (!query.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请求参数不正确");
        return ApiResponse.of(service.decide(Long.parseLong(auth.getName()), id, key, input));
    }
}
