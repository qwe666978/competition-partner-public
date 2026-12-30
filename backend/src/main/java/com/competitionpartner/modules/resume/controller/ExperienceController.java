package com.competitionpartner.modules.resume.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.*;
import com.competitionpartner.modules.resume.service.ExperienceService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/experiences")
public class ExperienceController {
    private final ExperienceService service;
    public ExperienceController(ExperienceService service){this.service=service;}
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Item> create(Authentication auth,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Create input,@RequestParam MultiValueMap<String,String> query){
        check(query,false);return ApiResponse.of(service.create(Long.parseLong(auth.getName()),key,input));
    }
    @GetMapping public ApiResponse<Page> list(Authentication auth,@RequestParam MultiValueMap<String,String> query){
        check(query,true);return ApiResponse.of(service.list(Long.parseLong(auth.getName()),number(query,"page",1),number(query,"size",20)));
    }
    @GetMapping("/overview")
    public ApiResponse<Overview> overview(Authentication auth, @RequestParam MultiValueMap<String,String> query) {
        check(query, false);
        return ApiResponse.of(service.overview(Long.parseLong(auth.getName())));
    }
    @GetMapping("/statuses")
    public ApiResponse<java.util.List<OwnerStatus>> statuses(Authentication auth,@RequestParam MultiValueMap<String,String> query) {
        if (query.size()!=1 || !query.containsKey("id")) throw invalid();
        return ApiResponse.of(service.statuses(Long.parseLong(auth.getName()),query.get("id")));
    }
    @GetMapping("/{id}") public ApiResponse<Item> detail(Authentication auth,@PathVariable String id,@RequestParam MultiValueMap<String,String> query){
        check(query,false);return ApiResponse.of(service.read(Long.parseLong(auth.getName()),id));
    }
    @PatchMapping("/{id}") public ApiResponse<Item> update(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Update input,@RequestParam MultiValueMap<String,String> query){
        check(query,false);return ApiResponse.of(service.update(Long.parseLong(auth.getName()),id,key,input));
    }
    @GetMapping("/{id}/revisions") public ApiResponse<History> history(Authentication auth,@PathVariable String id,@RequestParam MultiValueMap<String,String> query){
        check(query,true);return ApiResponse.of(service.history(Long.parseLong(auth.getName()),id,number(query,"page",1),number(query,"size",20)));
    }
    private static void check(MultiValueMap<String,String> query,boolean pagination){
        if(query.entrySet().stream().anyMatch(e->!pagination || !java.util.Set.of("page","size").contains(e.getKey()) || e.getValue().size()!=1))throw invalid();
    }
    private static int number(MultiValueMap<String,String> q,String key,int fallback){
        String s=q.getFirst(key);if(s==null)return fallback;if(!s.matches("[1-9][0-9]{0,6}"))throw invalid();
        try{return Integer.parseInt(s);}catch(NumberFormatException e){throw invalid();}
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请检查查询参数");}
}
