package com.competitionpartner.modules.user.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.user.dto.InvitationSettingsDtos.*;
import com.competitionpartner.modules.user.service.InvitationSettingsService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/invitation-settings")
public class InvitationSettingsController {
    private final InvitationSettingsService service;
    public InvitationSettingsController(InvitationSettingsService service){this.service=service;}
    @GetMapping public ApiResponse<Settings> read(Authentication auth,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query);return ApiResponse.of(service.read(Long.parseLong(auth.getName())));
    }
    @PutMapping public ApiResponse<Settings> update(Authentication auth,@Valid @RequestBody Update input,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query);return ApiResponse.of(service.update(Long.parseLong(auth.getName()),input));
    }
    private static void check(MultiValueMap<String,String> query){if(!query.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","邀请设置不接受查询参数");}
}
