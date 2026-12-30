package com.competitionpartner.modules.competition.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.competition.dto.CompetitionLeadDtos.*;
import com.competitionpartner.modules.competition.dto.ModerationDtos.VersionRequest;
import com.competitionpartner.modules.competition.service.CompetitionLeadService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class CompetitionLeadController {
    private final CompetitionLeadService service;
    public CompetitionLeadController(CompetitionLeadService service) { this.service=service; }
    @PostMapping("/competition-leads") @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Receipt> create(Authentication auth,@Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Create request) {
        return ApiResponse.of(service.create(actor(auth),key,request));
    }
    @GetMapping("/me/competition-leads")
    public ApiResponse<Page> own(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) { return ApiResponse.of(service.list(actor(auth),page,size,false)); }
    @GetMapping("/me/competition-leads/{id}")
    public ApiResponse<Detail> ownDetail(Authentication auth,@PathVariable String id) { return ApiResponse.of(service.detail(actor(auth),id(id),false)); }
    @GetMapping("/admin/competition-leads")
    public ApiResponse<Page> queue(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) { return ApiResponse.of(service.list(actor(auth),page,size,true)); }
    @GetMapping("/admin/competition-leads/{id}")
    public ApiResponse<Detail> reviewDetail(Authentication auth,@PathVariable String id) { return ApiResponse.of(service.detail(actor(auth),id(id),true)); }
    @PostMapping("/admin/competition-leads/{id}/claim")
    public ApiResponse<Receipt> claim(Authentication auth,@PathVariable String id,@Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody VersionRequest request) {
        return ApiResponse.of(service.claim(actor(auth),id(id),key,request.expectedVersion()));
    }
    @PostMapping("/admin/competition-leads/{id}/decide")
    public ApiResponse<Receipt> decide(Authentication auth,@PathVariable String id,@Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Decide request) {
        return ApiResponse.of(service.decide(actor(auth),id(id),key,request));
    }
    private static long actor(Authentication auth) { return Long.parseLong(auth.getName()); }
    private static long id(String value) {
        try { if(!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException(); return Long.parseLong(value); }
        catch (NumberFormatException e) { throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号格式不正确"); }
    }
}
