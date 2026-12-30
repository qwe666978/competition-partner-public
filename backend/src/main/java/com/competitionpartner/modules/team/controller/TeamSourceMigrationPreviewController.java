package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.team.service.TeamSourceMigrationPreviewService;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/teams/{id}/source-migration-preview")
public class TeamSourceMigrationPreviewController {
    private final TeamSourceMigrationPreviewService service;
    public TeamSourceMigrationPreviewController(TeamSourceMigrationPreviewService service){this.service=service;}
    @GetMapping
    public ApiResponse<TeamSourceMigrationPreviewService.Preview> read(Authentication auth,@PathVariable String id,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        if(!query.isEmpty() || !id.matches("[1-9][0-9]{0,18}"))throw invalid();
        try {return ApiResponse.of(service.read(Long.parseLong(auth.getName()),Long.parseLong(id)));}
        catch(NumberFormatException cause){throw invalid();}
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
