package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.TeamDtos.*;
import com.competitionpartner.modules.team.service.TeamService;
import com.competitionpartner.modules.team.service.TeamLifecycleService;
import com.competitionpartner.modules.team.service.RecruitmentClosureService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class TeamController {
    private final TeamService service;
    private final TeamLifecycleService lifecycle;
    private final RecruitmentClosureService closure;
    public TeamController(TeamService service,TeamLifecycleService lifecycle,RecruitmentClosureService closure){this.service=service;this.lifecycle=lifecycle;this.closure=closure;}
    @GetMapping("/me/team-summary")
    public ApiResponse<Summary> summary(Authentication auth,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        query(query,false);
        return ApiResponse.of(service.summary(actor(auth)));
    }
    @PostMapping("/me/teams/{id}/close-recruitment") public ApiResponse<RecruitmentCloseReceipt> close(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody RecruitmentClose body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(closure.close(actor(auth),id(id),key,body));}
    @PostMapping("/competitions/{scope}/teams") public ApiResponse<Receipt> create(Authentication auth,@PathVariable String scope,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Create body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(service.create(actor(auth),id(scope),key,body));}
    @GetMapping("/me/teams") public ApiResponse<Page> list(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,true);return ApiResponse.of(service.list(actor(auth),page,size));}
    @GetMapping("/me/teams/{id}") public ApiResponse<Detail> detail(Authentication auth,@PathVariable String id,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(service.detail(actor(auth),id(id)));}
    @PostMapping("/me/teams/{id}/complete") public ApiResponse<Receipt> complete(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Complete body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(lifecycle.complete(actor(auth),id(id),key,body));}
    @PostMapping("/me/teams/{id}/dissolve") public ApiResponse<Receipt> dissolve(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Dissolve body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(lifecycle.dissolve(actor(auth),id(id),key,body));}
    private static long actor(Authentication a){return Long.parseLong(a.getName());}
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){invalid();return 0;}}
    private static void query(MultiValueMap<String,String> q,boolean paged){if(q.entrySet().stream().anyMatch(e -> !paged || !java.util.Set.of("page","size").contains(e.getKey()) || e.getValue().size()!=1))invalid();}
    private static void invalid(){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
