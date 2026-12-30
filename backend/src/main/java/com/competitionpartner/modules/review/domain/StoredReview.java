package com.competitionpartner.modules.review.domain;

import java.time.Instant;

/** Internal persistence only; no HTTP binding or public projection. */
public record StoredReview(long teamId,long reviewerId,long revieweeId,long userLowId,long userHighId,
                          String policyVersion,Instant submittedAt) {}
