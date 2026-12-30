package com.competitionpartner.modules.review.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Pure timeline arithmetic. Callers must supply one team's trusted member histories. */
public final class CooperationTimeline {
    public record Membership(Instant joinedAt, Instant leftAt) {
        public Membership {
            Objects.requireNonNull(joinedAt, "joinedAt");
            if (leftAt != null && leftAt.isBefore(joinedAt)) {
                throw new IllegalArgumentException("Membership ends before it starts");
            }
        }
    }

    public record Result(Duration overlap, Instant thresholdReachedAt) {}

    private record Interval(Instant start, Instant end) {}

    /** Half-open intervals; open memberships and future facts are clipped at through. */
    public Result evaluate(List<Membership> left, List<Membership> right,
                           Instant through, Duration minimum) {
        Objects.requireNonNull(through, "through");
        Objects.requireNonNull(minimum, "minimum");
        if (minimum.isNegative() || minimum.isZero()) {
            throw new IllegalArgumentException("Minimum overlap must be positive");
        }
        var a = merge(left, through);
        var b = merge(right, through);
        var total = Duration.ZERO;
        Instant reached = null;
        int i = 0, j = 0;
        while (i < a.size() && j < b.size()) {
            var first = a.get(i);
            var second = b.get(j);
            var start = max(first.start(), second.start());
            var end = min(first.end(), second.end());
            if (start.isBefore(end)) {
                var length = Duration.between(start, end);
                var next = total.plus(length);
                if (reached == null && next.compareTo(minimum) >= 0) {
                    reached = start.plus(minimum.minus(total));
                }
                total = next;
            }
            int comparison = first.end().compareTo(second.end());
            if (comparison <= 0) i++;
            if (comparison >= 0) j++;
        }
        return new Result(total, reached);
    }

    private static List<Interval> merge(List<Membership> members, Instant through) {
        Objects.requireNonNull(members, "members");
        var sorted = new ArrayList<Interval>();
        for (var member : members) {
            Objects.requireNonNull(member, "member");
            var end = member.leftAt() == null ? through : min(member.leftAt(), through);
            if (member.joinedAt().isBefore(end)) sorted.add(new Interval(member.joinedAt(), end));
        }
        sorted.sort(Comparator.comparing(Interval::start).thenComparing(Interval::end));
        var merged = new ArrayList<Interval>();
        for (var next : sorted) {
            if (merged.isEmpty() || next.start().isAfter(merged.get(merged.size() - 1).end())) {
                merged.add(next);
            } else {
                var previous = merged.remove(merged.size() - 1);
                merged.add(new Interval(previous.start(), max(previous.end(), next.end())));
            }
        }
        return merged;
    }

    private static Instant min(Instant a, Instant b) { return a.isBefore(b) ? a : b; }
    private static Instant max(Instant a, Instant b) { return a.isAfter(b) ? a : b; }
}
