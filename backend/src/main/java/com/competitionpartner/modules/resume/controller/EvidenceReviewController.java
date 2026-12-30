package com.competitionpartner.modules.resume.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.EvidenceReviewDtos.*;
import com.competitionpartner.modules.resume.service.EvidenceReviewService;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/me/experiences/{id}/revisions/{version}/evidence-reviews")
public class EvidenceReviewController {
    private final EvidenceReviewService service;
    public EvidenceReviewController(EvidenceReviewService service){this.service=service;}
    private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
    private static void query(MultiValueMap<String,String> query,Set<String> allowed){if(query.entrySet().stream().anyMatch(e->!allowed.contains(e.getKey())||e.getValue().size()!=1))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请求参数不正确");}
    @PostMapping public ApiResponse<Receipt> submit(Authentication auth,@PathVariable String id,@PathVariable long version,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Submit input,@RequestParam MultiValueMap<String,String> query){query(query,Set.of());return ApiResponse.of(service.submit(actor(auth),id,version,key,input));}
    @GetMapping public ApiResponse<Page> list(Authentication auth,@PathVariable String id,@PathVariable long version,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam MultiValueMap<String,String> query){query(query,Set.of("page","size"));return ApiResponse.of(service.list(actor(auth),id,version,page,size));}
    @GetMapping("/{request}") public ApiResponse<Detail> read(Authentication auth,@PathVariable String id,@PathVariable long version,@PathVariable String request,@RequestParam MultiValueMap<String,String> query){query(query,Set.of());return ApiResponse.of(service.read(actor(auth),id,version,request));}
    @PostMapping("/{request}/withdraw") public ApiResponse<Receipt> withdraw(Authentication auth,@PathVariable String id,@PathVariable long version,@PathVariable String request,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Withdraw input,@RequestParam MultiValueMap<String,String> query){query(query,Set.of());return ApiResponse.of(service.withdraw(actor(auth),id,version,request,key,input));}
}
