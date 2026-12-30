package com.competitionpartner.modules.review.dto;

import java.time.Instant;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name="PrivateReviewEligibility")
public record ReviewEligibilityView(String state,String policyVersion,boolean submissionAvailable,
                                    Instant terminationAt,Instant opensAt,Instant closesAt) {}
