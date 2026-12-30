package com.competitionpartner.modules.review.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(name="ReviewAppealWindowView")
public record ReviewAppealWindowView(String state,String policyVersion,Instant firstDisplayedAt,
                                    Instant closesAt,boolean submissionAvailable) {}
