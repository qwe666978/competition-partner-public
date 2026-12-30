package com.competitionpartner.modules.review;

import com.competitionpartner.modules.review.domain.ReviewEligibility.*;
import com.competitionpartner.modules.review.service.CooperationTimeline.Membership;
import com.competitionpartner.modules.review.service.ReviewEligibilityCalculator;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReviewEligibilityCalculatorTest {
    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private final ReviewEligibilityCalculator calculator = new ReviewEligibilityCalculator();
    private static Instant hour(long n) { return START.plus(Duration.ofHours(n)); }
    private static Membership period(long from, long to) { return new Membership(hour(from), hour(to)); }
    private static List<Membership> open() { return List.of(new Membership(START, null)); }
    private static Request request(Instant now, List<Membership> left, List<Membership> right, Instant teamEnd, Instant eventEnd) {
        return new Request(10, 1, 2, true, false, now, left, right, teamEnd, eventEnd);
    }
    private Result endedAt200(Instant now) {
        return calculator.evaluate(request(now, List.of(period(0, 200)), open(), null, null));
    }

    @Test void exactMinimumIsEnoughButStillNeedsCoolingOff() {
        var r = calculator.evaluate(request(hour(168), List.of(period(0, 168)), open(), null, null));
        assertEquals(State.COOLING_OFF, r.state());
        assertEquals(Duration.ofHours(168), r.overlap());
        assertEquals(hour(168), r.thresholdReachedAt());
        assertEquals(hour(168), r.terminationAt());
        assertEquals(hour(216), r.opensAt());
        assertEquals(hour(888), r.closesAt());
        assertEquals("P10_V1", r.policyVersion());
    }

    @Test void oneNanosecondShortCannotBeRoundedIntoEligibility() {
        var end = hour(168).minusNanos(1);
        var r = calculator.evaluate(request(hour(1000), List.of(new Membership(START, end)), open(), null, null));
        assertEquals(State.INSUFFICIENT_OVERLAP, r.state());
        assertEquals(Duration.ofHours(168).minusNanos(1), r.overlap());
        assertNull(r.opensAt());
    }

    @Test void ongoingCooperationDoesNotOpenWindowBasedOnDurationAlone() {
        var r = calculator.evaluate(request(hour(300), open(), open(), null, null));
        assertEquals(State.COOPERATION_NOT_ENDED, r.state());
        assertEquals(hour(168), r.thresholdReachedAt());
        assertNull(r.terminationAt());
        assertNull(r.closesAt());
    }

    @Test void evaluationCannotEarnFutureCooperation() {
        var r = calculator.evaluate(request(hour(100), List.of(period(0, 500)), open(), null, null));
        assertEquals(State.INSUFFICIENT_OVERLAP, r.state());
        assertEquals(Duration.ofHours(100), r.overlap());
    }

    @Test void eitherMembersDepartureOpensWindowWithoutCaptainCompletion() {
        var left = endedAt200(hour(248));
        var right = calculator.evaluate(request(hour(248), open(), List.of(period(0, 200)), null, null));
        assertEquals(State.ELIGIBLE, left.state());
        assertEquals(hour(200), left.terminationAt());
        assertEquals(left, right);
    }

    @Test void teamCompletionStopsStillOpenMembershipTime() {
        var r = calculator.evaluate(request(hour(248), open(), open(), hour(200), null));
        assertEquals(State.ELIGIBLE, r.state());
        assertEquals(Duration.ofHours(200), r.overlap());
        assertEquals(hour(200), r.terminationAt());
    }

    @Test void approvedEventEndDoesNotRequireCaptainAction() {
        var r = calculator.evaluate(request(hour(248), open(), open(), null, hour(200)));
        assertEquals(State.ELIGIBLE, r.state());
        assertEquals(Duration.ofHours(200), r.overlap());
        assertEquals(hour(200), r.terminationAt());
    }

    @Test void earliestValidFactWinsRegardlessOfFactOrder() {
        var r = calculator.evaluate(request(hour(300), List.of(period(0, 200)), List.of(period(0, 210)), hour(250), hour(220)));
        assertEquals(hour(200), r.terminationAt());
        assertEquals(Duration.ofHours(200), r.overlap());
        var eventFirst = calculator.evaluate(request(hour(300), List.of(period(0, 220)), open(), hour(250), hour(190)));
        assertEquals(hour(190), eventFirst.terminationAt());
    }

    @Test void preThresholdDepartureDoesNotOpenWindowAndGapsDoNotCount() {
        var r = calculator.evaluate(request(hour(350), List.of(period(0, 72), period(96, 300)), open(), null, null));
        assertEquals(hour(192), r.thresholdReachedAt());
        assertEquals(hour(300), r.terminationAt());
        assertEquals(Duration.ofHours(276), r.overlap());
        assertEquals(State.ELIGIBLE, r.state());
    }

    @Test void futureTerminationDoesNotOpenWindowEarly() {
        var r = calculator.evaluate(request(hour(300), List.of(period(0, 400)), open(), hour(500), hour(450)));
        assertEquals(State.COOPERATION_NOT_ENDED, r.state());
        assertNull(r.opensAt());
    }

    @Test void teamEndBeforeMinimumCannotBeRepairedByLaterRejoining() {
        var r = calculator.evaluate(request(hour(600), List.of(period(0, 100), period(110, 500)), open(), hour(100), null));
        assertEquals(State.INSUFFICIENT_OVERLAP, r.state());
        assertEquals(Duration.ofHours(100), r.overlap());
    }

    @Test void eventEndBeforeMinimumStopsAccrualEvenIfMembersRemain() {
        var r = calculator.evaluate(request(hour(1000), open(), open(), null, hour(100)));
        assertEquals(State.INSUFFICIENT_OVERLAP, r.state());
        assertEquals(Duration.ofHours(100), r.overlap());
    }

    @Test void coolingOffExcludesInstantBeforeOpening() {
        assertEquals(State.COOLING_OFF, endedAt200(hour(248).minusNanos(1)).state());
    }

    @Test void exactOpeningIsIncluded() {
        assertEquals(State.ELIGIBLE, endedAt200(hour(248)).state());
    }

    @Test void instantBeforeDeadlineIsIncluded() {
        assertEquals(State.ELIGIBLE, endedAt200(hour(920).minusNanos(1)).state());
    }

    @Test void exactDeadlineIsExcludedAndThirtyDaysStartsAtTermination() {
        var r = endedAt200(hour(920));
        assertEquals(State.WINDOW_EXPIRED, r.state());
        assertEquals(hour(920), r.closesAt());
        assertEquals(Duration.ofHours(672), Duration.between(r.opensAt(), r.closesAt()));
    }

    @Test void laterRejoiningDoesNotResetWindowOrAddClosedTime() {
        var r = calculator.evaluate(request(hour(1000), List.of(period(0, 200), period(300, 900)), open(), null, null));
        assertEquals(State.WINDOW_EXPIRED, r.state());
        assertEquals(hour(200), r.terminationAt());
        assertEquals(hour(920), r.closesAt());
        assertEquals(Duration.ofHours(200), r.overlap());
    }

    @Test void duplicateHistoryCannotProduceExtraEligibility() {
        var r = calculator.evaluate(request(hour(1000), List.of(period(0, 100), period(0, 100)), open(), null, null));
        assertEquals(State.INSUFFICIENT_OVERLAP, r.state());
        assertEquals(Duration.ofHours(100), r.overlap());
    }

    @Test void noHistoryAndDisjointHistoryAreKnownInsufficientTime() {
        var empty = calculator.evaluate(request(hour(1000), List.of(), open(), null, null));
        var disjoint = calculator.evaluate(request(hour(1000), List.of(period(0, 200)), List.of(period(200, 500)), null, null));
        assertEquals(State.INSUFFICIENT_OVERLAP, empty.state());
        assertEquals(Duration.ZERO, empty.overlap());
        assertEquals(State.INSUFFICIENT_OVERLAP, disjoint.state());
        assertEquals(Duration.ZERO, disjoint.overlap());
    }

    @Test void selfReviewIsRejectedWithoutCooperationDetails() {
        var r = calculator.evaluate(new Request(10, 1, 1, true, false, hour(248), open(), open(), hour(200), null));
        assertEquals(State.SELF_REVIEW, r.state());
        assertNull(r.overlap());
        assertNull(r.terminationAt());
    }

    @Test void inactiveReviewerCannotReviewInsideTheWindow() {
        var r = calculator.evaluate(new Request(10, 1, 2, false, false, hour(248), open(), open(), hour(200), null));
        assertEquals(State.REVIEWER_INACTIVE, r.state());
        assertNull(r.overlap());
    }

    @Test void sameTeamDirectionCannotReviewAgainAfterRejoining() {
        var r = calculator.evaluate(new Request(10, 1, 2, true, true, hour(500), List.of(period(0, 200), period(300, 600)), open(), null, null));
        assertEquals(State.ALREADY_REVIEWED, r.state());
        assertNull(r.overlap());
    }

    @Test void actualHoursAcrossDaylightSavingDetermineTheThreshold() {
        var from = ZonedDateTime.parse("2026-10-26T00:00:00-04:00[America/New_York]").toInstant();
        var to = ZonedDateTime.parse("2026-11-02T00:00:00-05:00[America/New_York]").toInstant();
        var history = List.of(new Membership(from, to));
        var r = calculator.evaluate(request(to.plus(Duration.ofHours(48)), history, history, null, null));
        assertEquals(State.ELIGIBLE, r.state());
        assertEquals(Duration.ofHours(169), r.overlap());
        assertEquals(from.plus(Duration.ofHours(168)), r.thresholdReachedAt());
    }

    @Test void requestCopiesHistoryAndRejectsMissingOrInvalidFacts() {
        var mutable = new ArrayList<>(List.of(period(0, 200)));
        var request = request(hour(248), mutable, open(), null, null);
        mutable.clear();
        assertEquals(State.ELIGIBLE, calculator.evaluate(request).state());
        assertThrows(UnsupportedOperationException.class, () -> request.reviewerHistory().clear());
        assertThrows(IllegalArgumentException.class, () -> new Request(0, 1, 2, true, false, hour(0), open(), open(), null, null));
        assertThrows(IllegalArgumentException.class, () -> new Request(10, -1, 2, true, false, hour(0), open(), open(), null, null));
        assertThrows(NullPointerException.class, () -> request(null, open(), open(), null, null));
        assertThrows(NullPointerException.class, () -> request(hour(248), null, open(), null, null));
        assertThrows(NullPointerException.class, () -> request(hour(248), Arrays.asList((Membership) null), open(), null, null));
        assertThrows(NullPointerException.class, () -> calculator.evaluate(null));
    }
}
