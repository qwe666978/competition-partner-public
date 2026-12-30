package com.competitionpartner.modules.review.domain;

import java.time.Instant;

/** Internal persisted facts. Never return source/member identifiers directly to visitors. */
public record CooperationWindow(long teamId, long scopeId, long userLowId, long userHighId,
        long lowMembershipId, long highMembershipId, long sourceRevisionId,
        Instant sourceEndsAt, Instant teamEndedAt, String policyVersion, long overlapMicros,
        Instant thresholdReachedAt, Instant terminationAt, Instant opensAt, Instant closesAt,
        long preparedBy, Instant preparedAt) {}
