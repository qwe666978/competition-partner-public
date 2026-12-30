package com.competitionpartner.modules.resume.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.ResumeVerificationDtos.*;
import com.competitionpartner.modules.resume.service.ResumeVerificationService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/experiences/{id}/verification-settings")
public class ResumeVerificationController {
    private final ResumeVerificationService service;
    public ResumeVerificationController(ResumeVerificationService service) { this.service=service; }
    private static void check(MultiValueMap<String,String> query) {
        if(!query.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");
    }
    @GetMapping public ApiResponse<View> read(Authentication actor,@PathVariable String id,@RequestParam MultiValueMap<String,String> query) {
        check(query);return ApiResponse.of(service.read(Long.parseLong(actor.getName()),id));
    }
    @PostMapping public ApiResponse<Receipt> save(Authentication actor,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,
            @RequestBody Save input,@RequestParam MultiValueMap<String,String> query) {
        check(query);return ApiResponse.of(service.save(Long.parseLong(actor.getName()),id,key,input));
    }
}
