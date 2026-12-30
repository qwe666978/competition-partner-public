package com.competitionpartner.modules.review.dto;
import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class ReviewAppealDtos {
    private ReviewAppealDtos() {}
    public static final String POLICY="REVIEW_APPEAL_SUBMIT_V1";
    @Schema(name="PrivateReviewAppealSubmit")
    public record Submit(String policyVersion,@JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed,
        @JsonDeserialize(using=PrivateReviewDtos.TextValue.class) String reason) {}
    @Schema(name="PrivateReviewAppealReceipt")
    public record Receipt(String id,String state,String policyVersion,Instant submittedAt) {}
    @Schema(name="PrivateReviewAppealOwnView")
    public record View(String id,String state,String policyVersion,Instant submittedAt,String reason) {}
}
