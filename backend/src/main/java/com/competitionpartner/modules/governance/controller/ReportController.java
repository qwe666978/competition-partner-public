package com.competitionpartner.modules.governance.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.governance.dto.ReportDtos.*;
import com.competitionpartner.modules.governance.service.ReportService;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ReportController {
    private final ReportService service;
    public ReportController(ReportService service){this.service=service;}
    private long actor(Authentication auth){return Long.parseLong(auth.getName());}

    @GetMapping("/me/reports")
    public ApiResponse<List<History>> mine(Authentication auth,@RequestParam(defaultValue="1") int page){
        return ApiResponse.of(service.mine(actor(auth),page));
    }
    @PostMapping("/me/reports") @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String,String>> submit(Authentication auth,@RequestHeader("Idempotency-Key") UUID key,
                                                @Valid @RequestBody Submit body){
        return ApiResponse.of(Map.of("id",service.submit(actor(auth),key,body)));
    }
    @GetMapping("/admin/reports")
    public ApiResponse<List<Ticket>> tasks(Authentication auth,@RequestParam(defaultValue="false") boolean mine,
                                         @RequestParam(defaultValue="1") int page){
        return ApiResponse.of(service.queue(actor(auth),mine,page));
    }
    @PostMapping("/admin/reports/{id}/claim") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void claim(Authentication auth,@PathVariable UUID id,@Valid @RequestBody Confirm body){
        service.claim(actor(auth),id.toString());
    }
    @GetMapping("/admin/reports/{id}")
    public ApiResponse<Detail> detail(Authentication auth,@PathVariable UUID id){
        return ApiResponse.of(service.detail(actor(auth),id.toString()));
    }
    @PostMapping("/admin/reports/{id}/decision") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(Authentication auth,@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,
                       @Valid @RequestBody Decision body){
        service.decide(actor(auth),id.toString(),key,body);
    }
    @GetMapping("/admin/overview")
    public ApiResponse<Stats> stats(Authentication auth){
        return ApiResponse.of(service.stats(actor(auth)));
    }
    @GetMapping("/admin/overview/events")
    public ApiResponse<List<Event>> recent(Authentication auth){
        return ApiResponse.of(service.events(actor(auth)));
    }
}
