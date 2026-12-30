package com.competitionpartner.modules.competition.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.competition.dto.ArchiveAppealDtos.*;
import com.competitionpartner.modules.competition.service.ArchiveAppealReviewService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/archive-appeals")
public class ArchiveAppealReviewController {
    private final ArchiveAppealReviewService service;
    public ArchiveAppealReviewController(ArchiveAppealReviewService service){this.service=service;}
    @GetMapping public ApiResponse<AppealReviewPage> queue(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,true);return ApiResponse.of(service.queue(actor(auth),page,size));}
    @GetMapping("/{id}") public ApiResponse<AppealReviewDetail> detail(Authentication auth,@PathVariable String id,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.detail(actor(auth),id(id)));}
    @PostMapping("/{id}/decision") public ApiResponse<AppealDecisionReceipt> decide(Authentication auth,@PathVariable String id,@Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody AppealDecisionRequest body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false);return ApiResponse.of(service.decide(actor(auth),id(id),key,body));}
    private static void check(MultiValueMap<String,String> q,boolean pages){if(q.entrySet().stream().anyMatch(e -> !pages || !java.util.Set.of("page","size").contains(e.getKey()) || e.getValue().size()!=1))invalid();}
    private static long actor(Authentication a){return Long.parseLong(a.getName());}
    private static long id(String s){try{if(!s.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(s);}catch(NumberFormatException e){invalid();return 0;}}
    private static void invalid(){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
