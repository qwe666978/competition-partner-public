package com.competitionpartner.modules.resume.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.ExperienceMatchingSettingsDtos.*;
import com.competitionpartner.modules.resume.service.ExperienceMatchingSettingsService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/experience-matching-settings")
public class ExperienceMatchingSettingsController {
    private final ExperienceMatchingSettingsService service;
    public ExperienceMatchingSettingsController(ExperienceMatchingSettingsService service){this.service=service;}
    @GetMapping public ApiResponse<View> read(Authentication auth,@RequestParam MultiValueMap<String,String> query) {
        noQuery(query);return ApiResponse.of(service.read(Long.parseLong(auth.getName())));
    }
    @PutMapping public ApiResponse<Receipt> save(Authentication auth,@RequestHeader(value="Idempotency-Key",required=false) String key,
            @RequestBody Update input,@RequestParam MultiValueMap<String,String> query) {
        noQuery(query);return ApiResponse.of(service.save(Long.parseLong(auth.getName()),key,input));
    }
    private static void noQuery(MultiValueMap<String,String> query) {
        if(!query.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");
    }
}
