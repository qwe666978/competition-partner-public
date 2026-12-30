package com.competitionpartner.modules.competition.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.competition.dto.ArchiveAppealDtos.*;
import com.competitionpartner.modules.competition.service.ArchiveAppealService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/competition-drafts/{id}/archive-appeals")
public class ArchiveAppealController {
    private final ArchiveAppealService service;
    public ArchiveAppealController(ArchiveAppealService service){this.service=service;}
    @GetMapping public ApiResponse<ArchiveAppealPage> list(Authentication auth,@PathVariable String id,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        if(query.entrySet().stream().anyMatch(e -> !java.util.Set.of("page","size").contains(e.getKey()) || e.getValue().size()!=1)) invalid();
        return ApiResponse.of(service.list(Long.parseLong(auth.getName()),id(id),page,size));
    }
    @PostMapping public ApiResponse<ArchiveAppealReceipt> submit(Authentication auth,@PathVariable String id,@Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody ArchiveAppealRequest body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        if(!query.isEmpty()) invalid();
        return ApiResponse.of(service.submit(Long.parseLong(auth.getName()),id(id),key,body));
    }
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){invalid();return 0;}}
    private static void invalid(){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
