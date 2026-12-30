package com.competitionpartner.modules.team.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;

public final class RecruitmentReviewDtos {
    private RecruitmentReviewDtos() {}

    @Schema(name="RecruitmentReviewClaimRequest")
    public record Claim(@NotNull @Positive Long expectedVersion) {}

    @Schema(name="RecruitmentApprovalChecks")
    public record ApprovalChecks(@NotNull @AssertTrue Boolean sourceChecked,@NotNull @AssertTrue Boolean eligibilityChecked,
        @NotNull @AssertTrue Boolean positionsChecked,@NotNull @AssertTrue Boolean contentSafetyChecked) {}
    @Schema(name="RecruitmentApproveRequest")
    public record Approve(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason,
                           @NotNull @Valid ApprovalChecks checks) {}
    @Schema(name="RecruitmentApproveReceipt")
    public record Approval(String id,long reviewVersion,long teamVersion,String state) {}

    @Schema(name="RecruitmentReadiness")
    public record Readiness(String submissionId,long reviewVersion,long teamVersion,Instant evaluatedAt,
                            boolean automaticChecksPassed,boolean manualChecksRequired,List<String> issues) {}

    @Schema(name="RecruitmentRejectRequest")
    public record Reject(@NotNull @Positive Long expectedVersion, @NotBlank @Size(max=800) String reason) {}

    @Schema(name="RecruitmentRejectReceipt")
    public record Rejection(String id, long reviewVersion, String state) {}

    @Schema(name="RecruitmentReviewReceipt")
    public record Receipt(String id, long reviewVersion, String state, boolean claimed) {}

    @Schema(name="RecruitmentReviewQueueItem")
    public record Item(String id, String teamId, String scopeId, String name,
                       long submittedVersion, long reviewVersion, boolean claimed, Instant createdAt) {}

    @Schema(name="RecruitmentReviewQueuePage")
    public record Page(List<Item> items, int page, int size, long total) {}

    @Schema(name="RecruitmentReviewDetail")
    public record Detail(RecruitmentSubmissionDtos.Snapshot snapshot, long reviewVersion,
                         Instant claimedAt) {}
}
