package com.competitionpartner.modules.team.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.RecruitmentSubmissionDtos.*;
import com.competitionpartner.modules.team.service.RecruitmentSubmissionService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/me/teams/{team}/recruitment-submissions")
public class RecruitmentSubmissionController {
 private final RecruitmentSubmissionService service;
 public RecruitmentSubmissionController(RecruitmentSubmissionService service){this.service=service;}
 @GetMapping public ApiResponse<Page> list(Authentication auth,@PathVariable String team,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,true);return ApiResponse.of(service.list(actor(auth),id(team),page,size));}
 @GetMapping("/{id}") public ApiResponse<Snapshot> detail(Authentication auth,@PathVariable String team,@PathVariable String id,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.detail(actor(auth),id(team),id(id)));}
 @PostMapping public ApiResponse<Receipt> submit(Authentication auth,@PathVariable String team,@Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Submit body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.submit(actor(auth),id(team),key,body));}
 @PostMapping("/{id}/withdraw") public ApiResponse<Receipt> withdraw(Authentication auth,@PathVariable String team,@PathVariable String id,@Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Withdraw body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.withdraw(actor(auth),id(team),id(id),key,body));}
 private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
 private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){invalid();return 0;}}
 private static void check(MultiValueMap<String,String> q,boolean page){if(q.entrySet().stream().anyMatch(e->!page || !java.util.Set.of("page","size").contains(e.getKey()) || e.getValue().size()!=1))invalid();}
 private static void invalid(){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
