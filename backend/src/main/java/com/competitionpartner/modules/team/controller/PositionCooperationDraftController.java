package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.PositionCooperationDtos.*;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.service.PositionCooperationDraftService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/teams/{id}/position-cooperation-draft")
public class PositionCooperationDraftController {
    private final PositionCooperationDraftService service;
    public PositionCooperationDraftController(PositionCooperationDraftService service){this.service=service;}
    @GetMapping public ApiResponse<Draft> read(Authentication auth,@PathVariable String id,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query);return ApiResponse.of(service.read(Long.parseLong(auth.getName()),id(id)));
    }
    @PutMapping public ApiResponse<TeamDtos.Receipt> save(Authentication auth,@PathVariable String id,
            @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,
            @Valid @RequestBody Update body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query);return ApiResponse.of(service.save(Long.parseLong(auth.getName()),id(id),key,body));
    }
    private static void check(MultiValueMap<String,String> query){if(!query.isEmpty())throw invalid();}
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
