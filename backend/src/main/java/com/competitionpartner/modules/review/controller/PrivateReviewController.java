package com.competitionpartner.modules.review.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.review.dto.PrivateReviewDtos.*;
import com.competitionpartner.modules.review.service.PrivateReviewService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/teams/{team}/reviews/{target}")
public class PrivateReviewController {
    private final PrivateReviewService service;
    public PrivateReviewController(PrivateReviewService service){this.service=service;}
    @GetMapping public ApiResponse<View> read(Authentication auth,@PathVariable String team,@PathVariable String target,@RequestParam MultiValueMap<String,String> query){
        check(query);return ApiResponse.of(service.read(Long.parseLong(auth.getName()),id(team),id(target)));
    }
    @PostMapping public ApiResponse<Receipt> submit(Authentication auth,@PathVariable String team,@PathVariable String target,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Submit body,@RequestParam MultiValueMap<String,String> query){
        check(query);return ApiResponse.of(service.submit(Long.parseLong(auth.getName()),id(team),id(target),key,body));
    }
    private static void check(MultiValueMap<String,String> query){if(!query.isEmpty())throw invalid();}
    private static long id(String text){try{if(!text.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(text);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
