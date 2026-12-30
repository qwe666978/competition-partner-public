package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.RecruitmentReviewDtos.*;
import com.competitionpartner.modules.team.service.RecruitmentReviewService;
import com.competitionpartner.modules.team.service.RecruitmentRejectionService;
import com.competitionpartner.modules.team.service.RecruitmentReadinessService;
import com.competitionpartner.modules.team.service.RecruitmentApprovalService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/team-recruitment-submissions")
public class RecruitmentReviewController {
    private final RecruitmentReviewService service;
    private final RecruitmentRejectionService rejections;
    private final RecruitmentReadinessService readiness;
    private final RecruitmentApprovalService approvals;
    public RecruitmentReviewController(RecruitmentReviewService service,RecruitmentRejectionService rejections,RecruitmentReadinessService readiness,RecruitmentApprovalService approvals) {
        this.service = service;this.rejections=rejections;this.readiness=readiness;this.approvals=approvals;
    }

    @GetMapping
    public ApiResponse<Page> queue(Authentication auth, @RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="20") int size,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query, true);
        return ApiResponse.of(service.queue(actor(auth), page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<Detail> detail(Authentication auth, @PathVariable String id,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query, false);
        return ApiResponse.of(service.detail(actor(auth), id(id)));
    }

    @PostMapping("/{id}/claim")
    public ApiResponse<Receipt> claim(Authentication auth, @PathVariable String id,
            @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,
            @Valid @RequestBody Claim input,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query, false);
        return ApiResponse.of(service.claim(actor(auth), id(id), key, input));
    }

    private static long actor(Authentication auth) { return Long.parseLong(auth.getName()); }

    @PostMapping("/{id}/approve")
    public ApiResponse<Approval> approve(Authentication auth,@PathVariable String id,
            @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,
            @Valid @RequestBody Approve input,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){
        check(query,false);return ApiResponse.of(approvals.approve(actor(auth),id(id),key,input));
    }

    @GetMapping("/{id}/readiness")
    public ApiResponse<Readiness> readiness(Authentication auth,@PathVariable String id,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,false);
        return ApiResponse.of(readiness.inspect(actor(auth),id(id)));
    }

    @PostMapping("/{id}/reject")
    public ApiResponse<Rejection> reject(Authentication auth,@PathVariable String id,
            @Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,
            @Valid @RequestBody Reject input,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,false);
        return ApiResponse.of(rejections.reject(actor(auth),id(id),key,input));
    }
    private static long id(String value) {
        try {
            if (!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(value);
        } catch (NumberFormatException invalid) { bad(); return 0; }
    }
    private static void check(MultiValueMap<String,String> query, boolean page) {
        if (query.entrySet().stream().anyMatch(e -> !page || !java.util.Set.of("page","size").contains(e.getKey())
            || e.getValue().size()!=1 || e.getValue().stream().anyMatch(value -> value==null || value.isBlank()))) bad();
    }
    private static void bad() { throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "编号或查询参数不正确"); }
}
