package com.competitionpartner.modules.user.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.skill.SkillCatalog;
import com.competitionpartner.modules.user.dto.*;
import com.competitionpartner.modules.user.service.*;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class MatchingProfileController {
    private final MatchingProfileService profiles;
    private final SkillCatalog catalog;
    private final AccountService accounts;
    public MatchingProfileController(MatchingProfileService profiles,SkillCatalog catalog,AccountService accounts) {
        this.profiles=profiles; this.catalog=catalog; this.accounts=accounts;
    }
    @GetMapping("/profile-options") public ApiResponse<SkillCatalog.Options> options(Authentication authentication) {
        accounts.me(Long.parseLong(authentication.getName()));
        return ApiResponse.of(catalog.options());
    }
    @GetMapping("/me/matching-profile") public ApiResponse<MatchingProfileResponse> get(Authentication authentication) {
        return ApiResponse.of(profiles.get(Long.parseLong(authentication.getName())));
    }
    @PutMapping("/me/matching-profile") public ApiResponse<MatchingProfileResponse> update(Authentication authentication,@Valid @RequestBody MatchingProfileUpdate update) {
        return ApiResponse.of(profiles.update(Long.parseLong(authentication.getName()),update));
    }
}
