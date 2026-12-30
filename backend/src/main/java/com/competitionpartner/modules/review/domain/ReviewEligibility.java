package com.competitionpartner.modules.review.domain;

import com.competitionpartner.modules.review.service.CooperationTimeline.Membership;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Internal server facts; never bind this type to an HTTP request. */
public final class ReviewEligibility {
    private ReviewEligibility() {}

    public enum State {
        SELF_REVIEW, REVIEWER_INACTIVE, ALREADY_REVIEWED, INSUFFICIENT_OVERLAP,
        COOPERATION_NOT_ENDED, COOLING_OFF, WINDOW_EXPIRED, ELIGIBLE
    }

    public record Request(long teamId, long reviewerId, long revieweeId,
                          boolean reviewerActive, boolean alreadyReviewed,
                          Instant evaluatedAt, List<Membership> reviewerHistory,
                          List<Membership> revieweeHistory,
                          Instant teamEndedAt, Instant approvedEventEndedAt) {
        public Request {
            if (teamId <= 0 || reviewerId <= 0 || revieweeId <= 0) {
                throw new IllegalArgumentException("Team and user identities must be positive");
            }
            Objects.requireNonNull(evaluatedAt, "evaluatedAt");
            reviewerHistory = List.copyOf(reviewerHistory);
            revieweeHistory = List.copyOf(revieweeHistory);
        }
    }

    /** Overlap is null when account, identity or duplicate guards prevent calculation. */
    public record Result(String policyVersion, State state, Instant evaluatedAt,
                         Duration overlap, Instant thresholdReachedAt,
                         Instant terminationAt, Instant opensAt, Instant closesAt) {}
}
