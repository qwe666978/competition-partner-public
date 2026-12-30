package com.competitionpartner.modules.review.service;

import com.competitionpartner.modules.review.domain.ReviewEligibility.*;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Pure P10 calculation. Database authorization and atomic submission are not implemented here. */
public final class ReviewEligibilityCalculator {
    public static final String POLICY_VERSION = "P10_V1";
    public static final Duration MINIMUM_OVERLAP = Duration.ofHours(168);
    public static final Duration COOLING_OFF = Duration.ofHours(48);
    public static final Duration SUBMISSION_WINDOW = Duration.ofDays(30);
    private final CooperationTimeline timeline = new CooperationTimeline();

    public Result evaluate(Request request) {
        Objects.requireNonNull(request, "request");
        var now = request.evaluatedAt();
        if (request.reviewerId() == request.revieweeId()) return denied(State.SELF_REVIEW, now);
        if (!request.reviewerActive()) return denied(State.REVIEWER_INACTIVE, now);
        if (request.alreadyReviewed()) return denied(State.ALREADY_REVIEWED, now);

        // Closed teams/events stop earning time even if membership rows still appear active.
        var through = earlierOccurred(now, request.teamEndedAt(), now);
        through = earlierOccurred(through, request.approvedEventEndedAt(), now);
        var common = timeline.evaluate(request.reviewerHistory(), request.revieweeHistory(), through, MINIMUM_OVERLAP);
        var threshold = common.thresholdReachedAt();
        if (threshold == null) {
            return new Result(POLICY_VERSION, State.INSUFFICIENT_OVERLAP, now,
                    common.overlap(), null, null, null, null);
        }

        Instant termination = eligibleEnd(null, request.teamEndedAt(), threshold, now);
        termination = eligibleEnd(termination, request.approvedEventEndedAt(), threshold, now);
        for (var member : request.reviewerHistory()) {
            termination = eligibleEnd(termination, member.leftAt(), threshold, now);
        }
        for (var member : request.revieweeHistory()) {
            termination = eligibleEnd(termination, member.leftAt(), threshold, now);
        }
        if (termination == null) {
            return new Result(POLICY_VERSION, State.COOPERATION_NOT_ENDED, now,
                    common.overlap(), threshold, null, null, null);
        }

        // Rejoining neither extends the ended cooperation nor restarts its window.
        var ended = timeline.evaluate(request.reviewerHistory(), request.revieweeHistory(), termination, MINIMUM_OVERLAP);
        var opens = termination.plus(COOLING_OFF);
        var closes = termination.plus(SUBMISSION_WINDOW);
        var state = now.isBefore(opens) ? State.COOLING_OFF
                : !now.isBefore(closes) ? State.WINDOW_EXPIRED : State.ELIGIBLE;
        return new Result(POLICY_VERSION, state, now, ended.overlap(),
                ended.thresholdReachedAt(), termination, opens, closes);
    }

    private static Result denied(State state, Instant now) {
        return new Result(POLICY_VERSION, state, now, null, null, null, null, null);
    }

    private static Instant earlierOccurred(Instant current, Instant candidate, Instant now) {
        return candidate != null && !candidate.isAfter(now) && candidate.isBefore(current) ? candidate : current;
    }

    private static Instant eligibleEnd(Instant current, Instant candidate, Instant threshold, Instant now) {
        if (candidate == null || candidate.isBefore(threshold) || candidate.isAfter(now)) return current;
        return current == null || candidate.isBefore(current) ? candidate : current;
    }
}
