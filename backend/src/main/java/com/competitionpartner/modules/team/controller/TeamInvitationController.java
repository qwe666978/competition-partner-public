package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.TeamInvitationDtos.*;
import com.competitionpartner.modules.team.service.TeamInvitationService;
import com.competitionpartner.modules.team.domain.TeamRequestStatusFilter;
import com.competitionpartner.modules.team.domain.TeamInvitationDirection;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class TeamInvitationController {
    private final TeamInvitationService service;
    private final com.competitionpartner.modules.team.service.TeamJoinService joins;
    public TeamInvitationController(TeamInvitationService service,com.competitionpartner.modules.team.service.TeamJoinService joins){this.service=service;this.joins=joins;}
    @PostMapping("/me/team-invitations/{id}/accept")
    public ApiResponse<com.competitionpartner.modules.team.dto.TeamApplicationDtos.Receipt> accept(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Accept input,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(joins.accept(actor(auth),id(id),key,input));}
    @PostMapping("/me/teams/{team}/invitations")
    public ApiResponse<Receipt> create(Authentication auth,@PathVariable String team,@RequestHeader(value="Idempotency-Key",required=false) String key,
        @Valid @RequestBody Create input,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.create(actor(auth),id(team),key,input));}
    @GetMapping("/me/team-invitations")
    public ApiResponse<Page> list(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
        @RequestParam(defaultValue="ALL") TeamRequestStatusFilter status,
        @RequestParam(defaultValue="ALL") TeamInvitationDirection direction,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,true);return ApiResponse.of(service.list(actor(auth),page,size,status,direction));}
    @GetMapping("/me/team-invitations/{id}")
    public ApiResponse<Item> detail(Authentication auth,@PathVariable String id,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.detail(actor(auth),id(id)));}
    @PostMapping("/me/team-invitations/{id}/withdraw")
    public ApiResponse<Receipt> withdraw(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,
        @Valid @RequestBody Close input,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.close(actor(auth),id(id),key,input,true));}
    @PostMapping("/me/team-invitations/{id}/reject")
    public ApiResponse<Receipt> reject(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,
        @Valid @RequestBody Close input,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.close(actor(auth),id(id),key,input,false));}
    private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}}
    private static void check(MultiValueMap<String,String> query,boolean paged){if(query.entrySet().stream().anyMatch(e->!paged || !java.util.Set.of("page","size","status","direction").contains(e.getKey()) || e.getValue().size()!=1 || e.getValue().stream().anyMatch(v->v==null || v.isBlank()) || ("direction".equals(e.getKey()) && e.getValue().stream().anyMatch(v->!java.util.Set.of("ALL","RECEIVED","SENT","MANAGED").contains(v)))))throw invalid();}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
