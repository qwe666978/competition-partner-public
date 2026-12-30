package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.CaptainApplicationDtos.*;
import com.competitionpartner.modules.team.service.CaptainApplicationService;
import com.competitionpartner.modules.team.domain.TeamRequestStatusFilter;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/teams/{team}/applications")
public class CaptainApplicationController {
    private final com.competitionpartner.modules.team.service.TeamApplicationService actions;
    private final CaptainApplicationService service;
    private final com.competitionpartner.modules.team.service.TeamJoinService joins;
    public CaptainApplicationController(CaptainApplicationService service,com.competitionpartner.modules.team.service.TeamApplicationService actions,com.competitionpartner.modules.team.service.TeamJoinService joins){this.service=service;this.actions=actions;this.joins=joins;}
    @PostMapping("/{request}/approve") public ApiResponse<com.competitionpartner.modules.team.dto.TeamApplicationDtos.Receipt> approve(
        Authentication auth,@PathVariable String team,@PathVariable String request,
        @RequestHeader(value="Idempotency-Key",required=false) String key,
        @jakarta.validation.Valid @RequestBody com.competitionpartner.modules.team.dto.TeamApplicationDtos.Approve input,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,false);return ApiResponse.of(joins.approve(actor(auth),id(team),id(request),key,input));
    }
    @PostMapping("/{request}/reject") public ApiResponse<com.competitionpartner.modules.team.dto.TeamApplicationDtos.Receipt> reject(
        Authentication auth,@PathVariable String team,@PathVariable String request,
        @RequestHeader(value="Idempotency-Key",required=false) String key,
        @jakarta.validation.Valid @RequestBody com.competitionpartner.modules.team.dto.TeamApplicationDtos.Reject input,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,false);return ApiResponse.of(actions.reject(actor(auth),id(team),id(request),key,input));
    }
    @GetMapping public ApiResponse<Page> list(Authentication auth,@PathVariable String team,
        @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
        @RequestParam(defaultValue="ALL") TeamRequestStatusFilter status,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,true);return ApiResponse.of(service.list(actor(auth),id(team),page,size,status));
    }
    @GetMapping("/{request}") public ApiResponse<Detail> detail(Authentication auth,@PathVariable String team,@PathVariable String request,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,false);return ApiResponse.of(service.detail(actor(auth),id(team),id(request)));
    }
    private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}}
    private static void check(MultiValueMap<String,String> query,boolean paged) {
        if(query.entrySet().stream().anyMatch(e -> !paged || !java.util.Set.of("page","size","status").contains(e.getKey())
            || e.getValue().size()!=1 || e.getValue().stream().anyMatch(v->v==null || v.isBlank())))throw invalid();
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
