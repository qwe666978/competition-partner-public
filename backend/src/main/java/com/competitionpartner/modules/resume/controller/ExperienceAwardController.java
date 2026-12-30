package com.competitionpartner.modules.resume.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.ExperienceAwardDtos.*;
import com.competitionpartner.modules.resume.service.ExperienceAwardService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/experiences/{id}")
public class ExperienceAwardController {
    private final ExperienceAwardService service;
    public ExperienceAwardController(ExperienceAwardService service){this.service=service;}
    @GetMapping("/awards") public ApiResponse<View> current(Authentication auth,@PathVariable String id,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.read(actor(auth),id,null));}
    @GetMapping("/revisions/{version}/awards") public ApiResponse<View> revision(Authentication auth,@PathVariable String id,@PathVariable long version,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.read(actor(auth),id,version));}
    @PostMapping("/awards") public ApiResponse<View> add(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Add body,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.add(actor(auth),id,key,body));}
    private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
    @PostMapping("/awards/{awardId}/remove") public ApiResponse<View> remove(Authentication auth,@PathVariable String id,@PathVariable String awardId,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Remove body,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.remove(actor(auth),id,awardId,key,body));}
    @PatchMapping("/awards/{awardId}") public ApiResponse<View> update(Authentication auth,@PathVariable String id,@PathVariable String awardId,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Update body,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.update(actor(auth),id,awardId,key,body));}
    private static void check(MultiValueMap<String,String> query){if(!query.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");}
}
