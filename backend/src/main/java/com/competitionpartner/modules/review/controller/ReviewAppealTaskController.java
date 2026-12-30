package com.competitionpartner.modules.review.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.review.dto.ReviewAppealAccessDtos.*;
import com.competitionpartner.modules.review.service.ReviewAppealAccessService;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/review-appeal-tasks")
public class ReviewAppealTaskController {
    private final ReviewAppealAccessService service;
    public ReviewAppealTaskController(ReviewAppealAccessService service){this.service=service;}
    @GetMapping public ApiResponse<Page> list(Authentication auth,@RequestParam MultiValueMap<String,String> query){
        check(query,Set.of("scope","page","size"));
        return ApiResponse.of(service.list(Long.parseLong(auth.getName()),query.getFirst("scope")==null?"UNCLAIMED":query.getFirst("scope"),number(query,"page",1),number(query,"size",20)));
    }
    @PostMapping("/{id}/claim") public ApiResponse<Receipt> claim(Authentication auth,@PathVariable String id,@RequestBody Claim body,
        @RequestHeader(value="Idempotency-Key",required=false) String key,@RequestParam MultiValueMap<String,String> query){
        check(query,Set.of());return ApiResponse.of(service.claim(Long.parseLong(auth.getName()),id,key,body));
    }
    @GetMapping("/{id}") public ApiResponse<Detail> detail(Authentication auth,@PathVariable String id,@RequestParam MultiValueMap<String,String> query){
        check(query,Set.of());return ApiResponse.of(service.detail(Long.parseLong(auth.getName()),id));
    }
    @RequestMapping(value="/{id}",method=RequestMethod.HEAD) public void head(Authentication auth,@PathVariable String id,@RequestParam MultiValueMap<String,String> query){
        check(query,Set.of());service.head(Long.parseLong(auth.getName()),id);
    }
    private static void check(MultiValueMap<String,String> q,Set<String> allowed){if(q.entrySet().stream().anyMatch(e->!allowed.contains(e.getKey()) || e.getValue().size()!=1))throw invalid();}
    private static int number(MultiValueMap<String,String> q,String name,int fallback){var s=q.getFirst(name);if(s==null)return fallback;try{if(!s.matches("[1-9][0-9]{0,6}"))throw new NumberFormatException();return Integer.parseInt(s);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","分页或查询参数不正确");}
}
