package com.competitionpartner.modules.competition.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.competition.dto.ModerationDtos.*;
import com.competitionpartner.modules.competition.dto.DiscoveryDtos.Search;
import com.competitionpartner.modules.competition.service.*;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ModerationController {
    private final CompetitionSubmissionService submissions;
    private final CompetitionReviewService reviews;
    private final PublishedCompetitionService published;
    public ModerationController(CompetitionSubmissionService submissions,CompetitionReviewService reviews,PublishedCompetitionService published) {
        this.submissions=submissions; this.reviews=reviews; this.published=published;
    }
    @PostMapping("/me/competition-drafts/{id}/submit")
    public ApiResponse<ActionResult> submit(Authentication auth,@PathVariable String id,
        @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody VersionRequest request) {
        return ApiResponse.of(submissions.submit(actor(auth),id(id),key,request));
    }
    @PostMapping("/me/competition-drafts/{id}/withdraw")
    public ApiResponse<ActionResult> withdraw(Authentication auth,@PathVariable String id,
        @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody VersionRequest request) {
        return ApiResponse.of(submissions.withdraw(actor(auth),id(id),key,request));
    }
    @PostMapping("/me/competition-drafts/{id}/revisions")
    public ApiResponse<ActionResult> revision(Authentication auth,@PathVariable String id,
        @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody VersionRequest request) {
        return ApiResponse.of(submissions.newRevision(actor(auth),id(id),key,request));
    }
    @GetMapping("/admin/competition-submissions")
    public ApiResponse<QueuePage> queue(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) {
        return ApiResponse.of(reviews.queue(actor(auth),page,size));
    }
    @GetMapping("/admin/competition-submissions/{id}")
    public ApiResponse<ReviewDetail> detail(Authentication auth,@PathVariable String id) { return ApiResponse.of(reviews.detail(actor(auth),id(id))); }
    @PostMapping("/admin/competition-submissions/{id}/claim")
    public ApiResponse<ActionResult> claim(Authentication auth,@PathVariable String id,
        @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody VersionRequest request) {
        return ApiResponse.of(reviews.claim(actor(auth),id(id),key,request));
    }
    @PostMapping("/admin/competition-submissions/{id}/approve")
    public ApiResponse<ActionResult> approve(Authentication auth,@PathVariable String id,
        @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody ApproveRequest request) {
        return ApiResponse.of(reviews.approve(actor(auth),id(id),key,request));
    }
    @PostMapping("/admin/competition-submissions/{id}/reject")
    public ApiResponse<ActionResult> reject(Authentication auth,@PathVariable String id,
        @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody RejectRequest request) {
        return ApiResponse.of(reviews.reject(actor(auth),id(id),key,request));
    }
    @GetMapping("/competitions")
    public ApiResponse<PublicPage> list(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
        @RequestParam(required=false) String q,@RequestParam(required=false) String categoryCode,
        @RequestParam(required=false) String entryMode,@RequestParam(required=false) String locationMode,
        @RequestParam(required=false) String location,@RequestParam(required=false) String registrationStatus,
        @RequestParam(required=false) String closesFrom,@RequestParam(required=false) String closesBefore,
        @RequestParam(required=false) String sort,@RequestParam(required=false) String eventProgress,
        @Parameter(description="只看允许建队的公开赛事，不检查本人资格或是否已开始官方报名")
        @RequestParam(required=false) String teamCreatable) {
        return ApiResponse.of(published.list(page,size,new Search(q,categoryCode,entryMode,locationMode,location,
            registrationStatus,closesFrom,closesBefore,sort,eventProgress,teamCreatable)));
    }
    @GetMapping("/competitions/{id}")
    public ApiResponse<PublicDetail> competition(@PathVariable String id) { return ApiResponse.of(published.detail(id(id))); }
    private static long actor(Authentication auth) { return Long.parseLong(auth.getName()); }
    private static long id(String value) {
        try {
            if (!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(value);
        } catch (NumberFormatException e) { throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号格式不正确"); }
    }
}
