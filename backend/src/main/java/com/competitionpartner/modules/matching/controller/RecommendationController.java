package com.competitionpartner.modules.matching.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.matching.dto.RecommendationDtos.*;
import com.competitionpartner.modules.matching.service.RecommendationService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/me")
public class RecommendationController {
    private final RecommendationService service;
    public RecommendationController(RecommendationService service){this.service=service;}
    @GetMapping("/recommendations/positions") public ApiResponse<Page> own(Authentication auth,@RequestParam MultiValueMap<String,String> query){
        check(query,Set.of("sort","categoryCode","scopeId","cursor"));
        return ApiResponse.of(service.own(actor(auth),query.getFirst("sort"),query.getFirst("categoryCode"),optional(query.getFirst("scopeId")),query.getFirst("cursor")));
    }
    @GetMapping("/teams/{team}/recommendations/{code}") public ApiResponse<Page> teammates(Authentication auth,@PathVariable String team,@PathVariable String code,@RequestParam MultiValueMap<String,String> query){
        check(query,Set.of("sort","expectedRecruitmentVersion","candidateId","cursor"));if(!code.matches("[A-Za-z0-9_-]{1,40}"))throw invalid();
        return ApiResponse.of(service.teammates(actor(auth),id(team),id(query.getFirst("expectedRecruitmentVersion")),code,query.getFirst("sort"),optional(query.getFirst("candidateId")),query.getFirst("cursor")));
    }
    @GetMapping("/teams/{team}/recommendation-positions") public ApiResponse<Positions> positions(Authentication auth,@PathVariable String team,@RequestParam MultiValueMap<String,String> query){check(query,Set.of());return ApiResponse.of(service.positions(actor(auth),id(team)));}
    private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
    private static Long optional(String value){return value==null?null:id(value);}
    private static long id(String value){try{if(value==null || !value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}}
    private static void check(MultiValueMap<String,String> query,Set<String> keys){if(query.entrySet().stream().anyMatch(e->!keys.contains(e.getKey()) || e.getValue().size()!=1 || e.getValue().get(0)==null || e.getValue().get(0).isBlank()))throw invalid();}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请使用唯一、合法且受支持的推荐参数");}
}
