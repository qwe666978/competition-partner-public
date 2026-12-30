package com.competitionpartner.modules.user.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.user.dto.MeResponse;
import com.competitionpartner.modules.user.dto.ProfileUpdate;
import com.competitionpartner.modules.user.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {
    private final AccountService accounts;
    public MeController(AccountService accounts) { this.accounts=accounts; }
    @GetMapping public ApiResponse<MeResponse> me(Authentication authentication) {
        return ApiResponse.of(accounts.me(Long.parseLong(authentication.getName())));
    }
    @PatchMapping public ApiResponse<MeResponse> update(Authentication authentication,@Valid @RequestBody ProfileUpdate request) {
        return ApiResponse.of(accounts.update(Long.parseLong(authentication.getName()),request));
    }
}
