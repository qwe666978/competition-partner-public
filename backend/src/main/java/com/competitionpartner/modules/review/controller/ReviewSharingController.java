package com.competitionpartner.modules.review.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.review.dto.ReviewSharingDtos.*;
import com.competitionpartner.modules.review.service.ReviewSharingService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/v1/me/teams/{team}")
public class ReviewSharingController {
    private final ReviewSharingService service;
    public ReviewSharingController(ReviewSharingService service){this.service=service;}
    @GetMapping("/reviews/{target}/score-sharing")
    public ApiResponse<Settings> settings(Authentication auth,@PathVariable String team,@PathVariable String target,@RequestParam MultiValueMap<String,String> query){
        check(query);return ApiResponse.of(service.settings(Long.parseLong(auth.getName()),id(team),id(target)));
    }
    @PostMapping("/reviews/{target}/score-sharing")
    public ApiResponse<Settings> save(Authentication auth,@PathVariable String team,@PathVariable String target,@RequestParam MultiValueMap<String,String> query,
        @RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Save input){
        check(query);return ApiResponse.of(service.save(Long.parseLong(auth.getName()),id(team),id(target),key,input));
    }
    @GetMapping("/received-reviews/{author}")
    public ApiResponse<Received> received(Authentication auth,@PathVariable String team,@PathVariable String author,@RequestParam MultiValueMap<String,String> query,HttpServletRequest request){
        check(query);long actor=Long.parseLong(auth.getName()),t=id(team),a=id(author);
        return ApiResponse.of("HEAD".equals(request.getMethod())?service.receivedHead(actor,t,a):service.received(actor,t,a));
    }
    private static void check(MultiValueMap<String,String> query){if(!query.isEmpty())throw invalid();}
    private static long id(String text){try{if(!text.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(text);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
