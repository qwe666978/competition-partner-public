package com.competitionpartner.modules.review.dto;
import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class ReviewAppealDecisionDtos {
 private ReviewAppealDecisionDtos(){}
 public static final String POLICY="REVIEW_APPEAL_DECISION_V1";
 @Schema(name="ReviewAppealDecisionSubmit")
 public record Submit(String policyVersion,String outcome,
  @JsonDeserialize(using=PrivateReviewDtos.TextValue.class) String explanation,
  @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
 @Schema(name="ReviewAppealDecisionReceipt")
 public record Receipt(String id,String policyVersion,String outcome,Instant decidedAt){}
 @Schema(name="ReviewAppealPartyDecision")
 public record View(String outcome,String explanation,Instant decidedAt){}
}
