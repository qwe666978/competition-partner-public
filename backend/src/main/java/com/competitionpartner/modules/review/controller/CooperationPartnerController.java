package com.competitionpartner.modules.review.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.review.dto.CooperationPartnerDtos.Page;
import com.competitionpartner.modules.review.dto.CooperationPartnerDtos.Directory;
import com.competitionpartner.modules.review.service.CooperationPartnerService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
public class CooperationPartnerController {
    private final CooperationPartnerService service;
    public CooperationPartnerController(CooperationPartnerService service){this.service=service;}
    @GetMapping("/cooperation-partners")
    public ApiResponse<Directory> directory(Authentication auth, @RequestParam MultiValueMap<String,String> query) {
        validate(query);
        return ApiResponse.of(service.directory(Long.parseLong(auth.getName()),
                number(query,"page",1,1000000), number(query,"size",20,50)));
    }
    @GetMapping("/teams/{team}/cooperation-partners")
    public ApiResponse<Page> list(Authentication auth,@PathVariable String team,@RequestParam MultiValueMap<String,String> query){
        validate(query);
        return ApiResponse.of(service.list(Long.parseLong(auth.getName()),id(team),number(query,"page",1,1000000),number(query,"size",20,50)));
    }
    private static void validate(MultiValueMap<String,String> query) {
        if(query.entrySet().stream().anyMatch(e->!java.util.Set.of("page","size").contains(e.getKey()) || e.getValue().size()!=1))throw invalid();
    }
    private static int number(MultiValueMap<String,String> query,String key,int fallback,int maximum){
        var text=query.getFirst(key);if(text==null)return fallback;
        try{if(!text.matches("[1-9][0-9]*"))throw new NumberFormatException();int n=Integer.parseInt(text);if(n>maximum)throw new NumberFormatException();return n;}catch(NumberFormatException e){throw invalid();}
    }
    private static long id(String text){try{if(!text.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(text);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或分页参数不正确");}
}
