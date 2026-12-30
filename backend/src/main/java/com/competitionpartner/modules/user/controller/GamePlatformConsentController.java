package com.competitionpartner.modules.user.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.user.dto.GamePlatformConsentDtos.*;
import com.competitionpartner.modules.user.service.GamePlatformConsentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/game-platform-matching-consent")
public class GamePlatformConsentController {
    private final GamePlatformConsentService service;
    public GamePlatformConsentController(GamePlatformConsentService service) { this.service=service; }

    @GetMapping
    public ApiResponse<Consent> read(Authentication auth, @RequestParam MultiValueMap<String,String> query) {
        check(query);
        return ApiResponse.of(service.read(Long.parseLong(auth.getName())));
    }

    @PutMapping
    public ApiResponse<Consent> save(Authentication auth, @Valid @RequestBody Update body,
            @RequestParam MultiValueMap<String,String> query) {
        check(query);
        return ApiResponse.of(service.save(Long.parseLong(auth.getName()),body));
    }

    private static void check(MultiValueMap<String,String> query) {
        if(!query.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");
    }
}
