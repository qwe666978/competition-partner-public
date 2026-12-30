package com.competitionpartner.modules.review.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.review.dto.ReviewSummaryDtos.*;
import com.competitionpartner.modules.review.service.ReviewSummaryService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
public class ReviewSummaryController {
    private static final String AUTHOR="/teams/{team}/reviews/{target}/summary-consent";
    private final ReviewSummaryService service;
    public ReviewSummaryController(ReviewSummaryService service){this.service=service;}
    @GetMapping("/review-summary")
    public ApiResponse<Setting> owner(Authentication actor){
        return ApiResponse.of(service.owner(Long.parseLong(actor.getName())));
    }
    @PutMapping("/review-summary")
    public ApiResponse<Setting> owner(Authentication actor,@Valid @RequestBody Consent body){
        return ApiResponse.of(service.saveOwner(Long.parseLong(actor.getName()),body));
    }
    @GetMapping(AUTHOR)
    public ApiResponse<Setting> author(Authentication actor,@PathVariable long team,@PathVariable long target){
        return ApiResponse.of(service.author(Long.parseLong(actor.getName()),team,target));
    }
    @PutMapping(AUTHOR)
    public ApiResponse<Setting> author(Authentication actor,@PathVariable long team,@PathVariable long target,@Valid @RequestBody Consent body){
        return ApiResponse.of(service.saveAuthor(Long.parseLong(actor.getName()),team,target,body));
    }
}
