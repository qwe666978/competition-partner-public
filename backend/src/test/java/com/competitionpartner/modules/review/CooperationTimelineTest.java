package com.competitionpartner.modules.review;

import com.competitionpartner.modules.review.service.CooperationTimeline;
import com.competitionpartner.modules.review.service.CooperationTimeline.Membership;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CooperationTimelineTest {
    private static final Instant START = Instant.parse("2026-11-01T00:00:00Z");
    private final CooperationTimeline timeline = new CooperationTimeline();
    private static Instant hour(long value) { return START.plus(Duration.ofHours(value)); }
    private static Membership period(long from, long to) { return new Membership(hour(from), hour(to)); }
    private CooperationTimeline.Result evaluate(List<Membership> a, List<Membership> b, long through, long minimum) {
        return timeline.evaluate(a, b, hour(through), Duration.ofHours(minimum));
    }

    @Test void emptyHistoryDoesNotImplyCooperation() {
        var result = evaluate(List.of(), List.of(period(0, 10)), 20, 3);
        assertEquals(Duration.ZERO, result.overlap());
        assertNull(result.thresholdReachedAt());
    }

    @Test void disjointMembershipsDoNotCountAsCommonTime() {
        var result = evaluate(List.of(period(0, 5)), List.of(period(5, 10)), 20, 1);
        assertEquals(Duration.ZERO, result.overlap());
        assertNull(result.thresholdReachedAt());
    }

    @Test void onlyTheActualIntersectionCounts() {
        var result = evaluate(List.of(period(0, 10)), List.of(period(4, 20)), 30, 3);
        assertEquals(Duration.ofHours(6), result.overlap());
        assertEquals(hour(7), result.thresholdReachedAt());
    }

    @Test void mergingDuplicatesOverlapsAndAdjacentHistoryPreventsDoubleCounting() {
        var result = evaluate(List.of(period(0, 5), period(2, 7), period(0, 5), period(7, 10)),
                List.of(period(0, 10), period(3, 9)), 20, 10);
        assertEquals(Duration.ofHours(10), result.overlap());
        assertEquals(hour(10), result.thresholdReachedAt());
    }

    @Test void gapsDoNotCountButLaterOverlapMayReachTheThreshold() {
        var result = evaluate(List.of(period(0, 3), period(10, 20)), List.of(period(0, 20)), 30, 5);
        assertEquals(Duration.ofHours(13), result.overlap());
        assertEquals(hour(12), result.thresholdReachedAt());
    }

    @Test void firstThresholdIsNotMovedByLaterRejoining() {
        var result = evaluate(List.of(period(0, 5), period(10, 20)), List.of(period(0, 20)), 30, 3);
        assertEquals(hour(3), result.thresholdReachedAt());
    }

    @Test void unknownDepartureIsClippedAtEvaluationTime() {
        var result = evaluate(List.of(new Membership(hour(0), null)), List.of(period(2, 30)), 10, 8);
        assertEquals(Duration.ofHours(8), result.overlap());
        assertEquals(hour(10), result.thresholdReachedAt());
    }

    @Test void futureMembershipAndFutureDepartureCannotInventElapsedTime() {
        var result = evaluate(List.of(period(0, 30), period(40, 50)), List.of(period(0, 60)), 10, 11);
        assertEquals(Duration.ofHours(10), result.overlap());
        assertNull(result.thresholdReachedAt());
    }

    @Test void evaluationBeforeJoinProducesKnownZero() {
        var result = evaluate(List.of(period(5, 10)), List.of(period(5, 10)), 0, 1);
        assertEquals(Duration.ZERO, result.overlap());
        assertNull(result.thresholdReachedAt());
    }

    @Test void zeroLengthMembershipIsNotDuration() {
        var result = evaluate(List.of(period(0, 0)), List.of(period(0, 10)), 20, 1);
        assertEquals(Duration.ZERO, result.overlap());
    }

    @Test void usesExactNanosecondBoundariesInsteadOfRoundingHours() {
        var one = List.of(new Membership(START, START.plusSeconds(1)));
        assertEquals(START.plusSeconds(1), timeline.evaluate(one, one, START.plusSeconds(1), Duration.ofSeconds(1)).thresholdReachedAt());
        var shortResult = timeline.evaluate(one, one, START.plusSeconds(1).minusNanos(1), Duration.ofSeconds(1));
        assertEquals(Duration.ofSeconds(1).minusNanos(1), shortResult.overlap());
        assertNull(shortResult.thresholdReachedAt());
    }

    @Test void swappedAndUnsortedHistoriesProduceIdenticalResultsWithoutMutatingInputs() {
        var a = new ArrayList<>(List.of(period(8, 15), period(0, 4)));
        var b = new ArrayList<>(List.of(period(2, 12), period(1, 2)));
        var originalA = List.copyOf(a);
        var originalB = List.copyOf(b);
        assertEquals(evaluate(a, b, 20, 5), evaluate(b, a, 20, 5));
        assertEquals(originalA, a);
        assertEquals(originalB, b);
    }

    @Test void actualTimelineHandlesDaylightSavingWithoutAssumingCalendarDays() {
        var start = ZonedDateTime.parse("2026-10-31T12:00:00-04:00[America/New_York]").toInstant();
        var end = ZonedDateTime.parse("2026-11-01T12:00:00-05:00[America/New_York]").toInstant();
        var members = List.of(new Membership(start, end));
        var result = timeline.evaluate(members, members, end, Duration.ofHours(24));
        assertEquals(Duration.ofHours(25), result.overlap());
        assertEquals(start.plus(Duration.ofHours(24)), result.thresholdReachedAt());
    }

    @Test void rejectsInvalidHistoryAndMissingInputsInsteadOfAssumingEligibility() {
        assertThrows(IllegalArgumentException.class, () -> new Membership(hour(2), hour(1)));
        assertThrows(NullPointerException.class, () -> new Membership(null, null));
        assertThrows(NullPointerException.class, () -> timeline.evaluate(null, List.of(), START, Duration.ofSeconds(1)));
        assertThrows(NullPointerException.class, () -> timeline.evaluate(List.of(), List.of(), null, Duration.ofSeconds(1)));
        assertThrows(NullPointerException.class, () -> timeline.evaluate(List.of(), List.of(), START, null));
        assertThrows(IllegalArgumentException.class, () -> timeline.evaluate(List.of(), List.of(), START, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> timeline.evaluate(List.of(), List.of(), START, Duration.ofSeconds(-1)));
    }
}
