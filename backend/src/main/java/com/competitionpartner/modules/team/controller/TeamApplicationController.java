package com.competitionpartner.modules.team.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.TeamApplicationDtos.*;
import com.competitionpartner.modules.team.service.TeamApplicationService;
import com.competitionpartner.modules.team.domain.TeamRequestStatusFilter;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1")
public class TeamApplicationController {
    private final TeamApplicationService service;
    public TeamApplicationController(TeamApplicationService service){this.service=service;}
    @PostMapping("/teams/{team}/applications")
    public ApiResponse<Receipt> submit(Authentication auth,@PathVariable String team,@RequestHeader(value="Idempotency-Key",required=false) String key,
        @Valid @RequestBody Submit input,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.submit(actor(auth),id(team),key,input));}
    @GetMapping("/me/team-applications")
    public ApiResponse<Page> list(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
        @RequestParam(defaultValue="ALL") TeamRequestStatusFilter status,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,true);return ApiResponse.of(service.list(actor(auth),page,size,status));}
    @GetMapping("/me/team-applications/{id}")
    public ApiResponse<Item> detail(Authentication auth,@PathVariable String id,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.detail(actor(auth),id(id)));}
    @PostMapping("/me/team-applications/{id}/withdraw")
    public ApiResponse<Receipt> withdraw(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,
        @Valid @RequestBody Withdraw input,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.withdraw(actor(auth),id(id),key,input));}
    private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}}
    private static void check(MultiValueMap<String,String> query,boolean paged){if(query.entrySet().stream().anyMatch(e -> !paged || !java.util.Set.of("page","size","status").contains(e.getKey())
        || e.getValue().size()!=1 || e.getValue().stream().anyMatch(v -> v==null || v.isBlank())))throw invalid();}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
