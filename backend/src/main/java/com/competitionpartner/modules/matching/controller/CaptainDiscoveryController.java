package com.competitionpartner.modules.matching.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.matching.service.CaptainDiscoveryService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/teams/{team}/candidate-discovery")
public class CaptainDiscoveryController {
    private final CaptainDiscoveryService service;
    public CaptainDiscoveryController(CaptainDiscoveryService service){this.service=service;}
    @GetMapping public ApiResponse<CaptainDiscoveryService.Page> read(Authentication auth,@PathVariable String team,
            @RequestParam MultiValueMap<String,String> query) {
        if(query.entrySet().stream().anyMatch(e->!java.util.Set.of("positionCode","expectedRecruitmentVersion","afterUserId").contains(e.getKey()) || e.getValue().size()!=1))throw invalid();
        var code=query.getFirst("positionCode");
        if(code==null || !code.matches("[A-Za-z0-9_-]{1,40}"))throw invalid();
        var after=query.getFirst("afterUserId");
        return ApiResponse.of(service.read(Long.parseLong(auth.getName()),id(team),id(query.getFirst("expectedRecruitmentVersion")),code,after==null?null:id(after)));
    }
    private static long id(String value){try{if(value==null || !value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供唯一且合法的已审岗位、招募版本和续查编号");}
}
