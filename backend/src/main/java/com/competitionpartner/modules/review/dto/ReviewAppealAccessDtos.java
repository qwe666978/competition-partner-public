package com.competitionpartner.modules.review.dto;

import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ReviewAppealAccessDtos {
    private ReviewAppealAccessDtos() {}
    public static final String POLICY = "REVIEW_APPEAL_ACCESS_V1";
    @Schema(name="ReviewAppealAuthorizationCommand")
    public record Save(String policyVersion,
        @JsonDeserialize(using=ReviewSharingDtos.VersionValue.class) Long expectedVersion,
        @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean allowReview,
        @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed) {}
    @Schema(name="ReviewAppealAuthorizationSettings")
    public record Settings(String policyVersion,boolean allowReview,long version) {}
    @Schema(name="ReviewAppealClaimCommand")
    public record Claim(String policyVersion,
        @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed) {}
    @Schema(name="ReviewAppealTask")
    public record Task(String id,Instant submittedAt,String state) {}
    @Schema(name="ReviewAppealTaskPage")
    public record Page(List<Task> items,long total,int page,int size) {}
    @Schema(name="ReviewAppealClaimReceipt")
    public record Receipt(String id,String state,Instant claimedAt) {}
    @Schema(name="ReviewAppealMembershipFacts")
    public record Facts(String policyVersion,boolean sameTeamHistoryRecorded,boolean minimumOverlapSatisfied) {}
    @Schema(name="ReviewAppealTaskDetail")
    public record Detail(Task task,String reason,PrivateReviewDtos.Scores scores,Facts memberFacts,String notice) {}
}
