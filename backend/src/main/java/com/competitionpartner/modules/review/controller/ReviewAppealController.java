package com.competitionpartner.modules.review.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.review.dto.ReviewAppealDtos.*;
import com.competitionpartner.modules.review.service.ReviewAppealService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/me/teams/{team}/received-reviews/{author}/appeal")
public class ReviewAppealController {
    private final ReviewAppealService service;
    public ReviewAppealController(ReviewAppealService service){this.service=service;}
    @GetMapping public ApiResponse<View> read(Authentication auth,@PathVariable String team,@PathVariable String author,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.read(Long.parseLong(auth.getName()),id(team),id(author)));}
    @PostMapping public ApiResponse<Receipt> submit(Authentication auth,@PathVariable String team,@PathVariable String author,@RequestParam MultiValueMap<String,String> query,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Submit input){check(query);return ApiResponse.of(service.submit(Long.parseLong(auth.getName()),id(team),id(author),key,input));}
    private static void check(MultiValueMap<String,String> q){if(!q.isEmpty())throw invalid();}
    private static long id(String s){try{if(!s.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(s);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
