package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.TeamSourceMigrationDtos.*;
import com.competitionpartner.modules.team.service.TeamSourceMigrationService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/teams/{id}/source-migrations")
public class TeamSourceMigrationController {
    private final TeamSourceMigrationService service;
    public TeamSourceMigrationController(TeamSourceMigrationService service){this.service=service;}
    @PostMapping
    public ApiResponse<Receipt> migrate(Authentication auth,@PathVariable String id,
        @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Migrate body,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        long team;
        try {if(!query.isEmpty() || !id.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();team=Long.parseLong(id);}
        catch(NumberFormatException e){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
        return ApiResponse.of(service.migrate(Long.parseLong(auth.getName()),team,key,body));
    }
}
