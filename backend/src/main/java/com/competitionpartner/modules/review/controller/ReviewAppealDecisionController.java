package com.competitionpartner.modules.review.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.review.dto.ReviewAppealDecisionDtos.*;
import com.competitionpartner.modules.review.service.ReviewAppealDecisionService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1")
public class ReviewAppealDecisionController {
 private final ReviewAppealDecisionService service;
 public ReviewAppealDecisionController(ReviewAppealDecisionService service){this.service=service;}
 @PostMapping("/admin/review-appeal-tasks/{id}/decision")
 public ApiResponse<Receipt> decide(Authentication auth,@PathVariable String id,@RequestBody Submit body,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestParam MultiValueMap<String,String> query){
  check(query);return ApiResponse.of(service.decide(Long.parseLong(auth.getName()),id,key,body));
 }
 @GetMapping("/me/teams/{team}/received-reviews/{author}/appeal/decision")
 public ApiResponse<View> recipient(Authentication auth,@PathVariable String team,@PathVariable String author,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.result(Long.parseLong(auth.getName()),id(team),id(author),true));}
 @GetMapping("/me/teams/{team}/reviews/{target}/appeal-decision")
 public ApiResponse<View> author(Authentication auth,@PathVariable String team,@PathVariable String target,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.result(Long.parseLong(auth.getName()),id(team),id(target),false));}
 private static void check(MultiValueMap<String,String> q){if(!q.isEmpty())throw invalid();}
 private static long id(String s){try{if(!s.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(s);}catch(NumberFormatException e){throw invalid();}}
 private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
