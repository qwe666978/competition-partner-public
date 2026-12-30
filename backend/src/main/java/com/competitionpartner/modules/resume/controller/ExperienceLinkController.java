package com.competitionpartner.modules.resume.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.ExperienceLinkDtos.*;
import com.competitionpartner.modules.resume.service.ExperienceLinkService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/experiences/{id}")
public class ExperienceLinkController {
    private final ExperienceLinkService service;
    public ExperienceLinkController(ExperienceLinkService service){this.service=service;}
    @GetMapping("/team-link-candidates") public ApiResponse<Candidates> candidates(Authentication auth,@PathVariable String id,@RequestParam MultiValueMap<String,String> query){check(query,true);return ApiResponse.of(service.candidates(actor(auth),id,number(query,"page",1),number(query,"size",20)));}
    @GetMapping("/team-link") public ApiResponse<View> current(Authentication auth,@PathVariable String id,@RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.read(actor(auth),id,null));}
    @GetMapping("/revisions/{version}/team-link") public ApiResponse<View> revision(Authentication auth,@PathVariable String id,@PathVariable long version,@RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.read(actor(auth),id,version));}
    @PostMapping("/team-link") public ApiResponse<View> change(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Change body,@RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.change(actor(auth),id,key,body));}
    private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
    private static void check(MultiValueMap<String,String> query,boolean pagination){if(query.entrySet().stream().anyMatch(e->!pagination || !java.util.Set.of("page","size").contains(e.getKey()) || e.getValue().size()!=1))throw invalid();}
    private static int number(MultiValueMap<String,String> q,String name,int fallback){var s=q.getFirst(name);if(s==null)return fallback;if(!s.matches("[1-9][0-9]{0,6}"))throw invalid();try{return Integer.parseInt(s);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请检查查询参数");}
}
