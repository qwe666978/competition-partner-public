package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.PositionSportLevelDtos.*;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.service.PositionSportLevelDraftService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/teams/{id}/positions/{code}/sport-level-draft")
public class PositionSportLevelDraftController {
    private final PositionSportLevelDraftService service;
    public PositionSportLevelDraftController(PositionSportLevelDraftService service){this.service=service;}
    @GetMapping public ApiResponse<Draft> read(Authentication auth,@PathVariable String id,@PathVariable String code,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){
        check(code,query);return ApiResponse.of(service.read(Long.parseLong(auth.getName()),id(id),code));
    }
    @GetMapping("/available-scale") public ApiResponse<Available> available(Authentication auth,@PathVariable String id,@PathVariable String code,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){
        check(code,query);return ApiResponse.of(service.available(Long.parseLong(auth.getName()),id(id),code));
    }
    @PutMapping public ApiResponse<TeamDtos.Receipt> save(Authentication auth,@PathVariable String id,@PathVariable String code,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Update body,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){
        check(code,query);return ApiResponse.of(service.save(Long.parseLong(auth.getName()),id(id),code,key,body));
    }
    private static void check(String code,MultiValueMap<String,String> query){if(!query.isEmpty() || !code.matches("[A-Za-z0-9_-]{1,40}"))throw invalid();}
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号、岗位编码或查询参数不正确");}
}
