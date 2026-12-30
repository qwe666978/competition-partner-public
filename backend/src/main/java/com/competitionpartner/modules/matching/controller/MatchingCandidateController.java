package com.competitionpartner.modules.matching.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.matching.service.MatchingCandidateService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/matches/positions")
public class MatchingCandidateController {
    private final MatchingCandidateService service;
    public MatchingCandidateController(MatchingCandidateService service){this.service=service;}
    @Operation(summary="本人待确认岗位：最多检查50个、返回20个，无总数或分数")
    @GetMapping public ApiResponse<MatchingCandidateService.Page> read(Authentication auth,@RequestParam MultiValueMap<String,String> query){
        if(query.entrySet().stream().anyMatch(e->!java.util.Set.of("sort","categoryCode","cursor").contains(e.getKey()) || e.getValue().size()!=1 || e.getValue().get(0)==null || e.getValue().get(0).isBlank()))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供唯一且支持的查询参数");
        return ApiResponse.of(service.read(Long.parseLong(auth.getName()),query.getFirst("sort"),query.getFirst("categoryCode"),query.getFirst("cursor")));
    }
}
