package com.competitionpartner.modules.review.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.review.dto.ReviewFollowupDtos.*;
import com.competitionpartner.modules.review.service.ReviewFollowupService;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ReviewFollowupController {
    private static final String OWN="/me/review-followups/{id}";
    private static final String TASKS="/admin/review-rechecks";
    private final ReviewFollowupService service;
    public ReviewFollowupController(ReviewFollowupService service){this.service=service;}
    private long actor(Authentication auth){return Long.parseLong(auth.getName());}

    @GetMapping(OWN)
    public ApiResponse<Own> mine(Authentication auth,@PathVariable UUID id){
        return ApiResponse.of(service.mine(actor(auth),id.toString()));
    }
    @PostMapping(OWN+"/notes") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(Authentication auth,@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,
                    @Valid @RequestBody Submission input){
        service.submit(actor(auth),id.toString(),false,key,input);
    }
    @PostMapping(OWN+"/recheck") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void request(Authentication auth,@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,
                        @Valid @RequestBody Submission input){
        service.submit(actor(auth),id.toString(),true,key,input);
    }
    @PutMapping(OWN+"/notes/{note}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeNote(Authentication auth,@PathVariable UUID id,@PathVariable long note,
                           @RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody Authorization input){
        service.permission(actor(auth),id.toString(),note,key,input);
    }
    @PutMapping(OWN+"/recheck") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void change(Authentication auth,@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,
                       @Valid @RequestBody Authorization input){
        service.permission(actor(auth),id.toString(),null,key,input);
    }
    @GetMapping("/admin/review-appeal-tasks/{id}/notes")
    public ApiResponse<List<SharedNote>> notes(Authentication auth,@PathVariable UUID id){
        return ApiResponse.of(service.originalNotes(actor(auth),id.toString()));
    }
    @GetMapping(TASKS)
    public ApiResponse<List<WorkItem>> queue(Authentication auth,@RequestParam(defaultValue="1") int page){
        return ApiResponse.of(service.queue(actor(auth),page));
    }
    @PostMapping(TASKS+"/{id}/claim") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void claim(Authentication auth,@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,
                      @Valid @RequestBody Confirm body){
        service.claim(actor(auth),id.toString(),key,body);
    }
    @GetMapping(TASKS+"/{id}")
    public ApiResponse<Detail> detail(Authentication auth,@PathVariable UUID id){
        return ApiResponse.of(service.detail(actor(auth),id.toString()));
    }
    @PostMapping(TASKS+"/{id}/decision") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(Authentication auth,@PathVariable UUID id,@RequestHeader("Idempotency-Key") UUID key,
                       @Valid @RequestBody Decision input){
        service.decide(actor(auth),id.toString(),key,input);
    }
}
