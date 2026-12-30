package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.TimeMatch.*;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import java.math.*;
import java.time.*;
import java.util.*;

/** Pure time-v1: constant-offset segments map local recurring slots onto the real timeline. */
public final class CommonTimeCalculator {
    public static final String VERSION="time-v1";
    private static final MathContext PRECISION=MathContext.DECIMAL128;
    private static final BigDecimal WEEK_SECONDS=new BigDecimal("604800");
    public Result evaluate(Request request) {
        Objects.requireNonNull(request);
        var start=request.evaluatedAt();var requirement=request.requirement();
        // A known passed deadline already prevents matching, even if the other deadline is unknown.
        if(request.recruitmentDeadline()!=null && !start.isBefore(request.recruitmentDeadline()) ||
           request.registrationDeadline()!=null && !start.isBefore(request.registrationDeadline()))
            return unknown(State.EXPIRED,start,null,HardState.FAIL);
        if(request.recruitmentDeadline()==null || request.registrationDeadline()==null)
            return unknown(State.UNKNOWN_WINDOW,start,null,HardState.UNKNOWN);
        var end=min(start.plus(Duration.ofDays(28)),min(request.recruitmentDeadline(),request.registrationDeadline()));
        if(Boolean.FALSE.equals(requirement.synchronousRequired())) {
            if(Boolean.TRUE.equals(requirement.leftAcceptsAsync()) && Boolean.TRUE.equals(requirement.rightAcceptsAsync()))
                return new Result(State.ASYNC,start,end,null,null,BigDecimal.ONE,HardState.PASS);
            return unknown(State.UNKNOWN_ASYNC,start,end,HardState.PASS);
        }
        var unknownHard=requirement.hardMinimum()?HardState.UNKNOWN:HardState.PASS;
        if(requirement.synchronousRequired()==null || requirement.weeklyHours()==null)
            return unknown(State.UNKNOWN_REQUIREMENT,start,end,unknownHard);
        if(request.left()==null || request.right()==null || request.left().slots().isEmpty() || request.right().slots().isEmpty())
            return unknown(State.UNKNOWN_AVAILABILITY,start,end,unknownHard);
        var overlap=intersection(expand(request.left(),start,end),expand(request.right(),start,end));
        BigDecimal seconds=BigDecimal.ZERO;
        for(var interval:overlap) seconds=seconds.add(seconds(Duration.between(interval.start(),interval.end())));
        var weekly=seconds.multiply(WEEK_SECONDS).divide(seconds(Duration.between(start,end)),PRECISION)
            .divide(new BigDecimal("3600"),PRECISION);
        var feature=MatchingFeatures.timeRatio(weekly,requirement.weeklyHours());
        // Compare exact cross products at the hard boundary; never compare rounded display hours.
        boolean meets=seconds.multiply(WEEK_SECONDS).compareTo(requirement.weeklyHours().multiply(new BigDecimal("3600"))
            .multiply(seconds(Duration.between(start,end))))>=0;
        return new Result(State.KNOWN,start,end,seconds.divide(new BigDecimal("3600"),PRECISION),weekly,feature,
            requirement.hardMinimum() && !meets?HardState.FAIL:HardState.PASS);
    }
    private static Result unknown(State state,Instant start,Instant end,HardState hard){return new Result(state,start,end,null,null,null,hard);}
    private static List<Interval> expand(Schedule schedule,Instant start,Instant end) {
        var result=new ArrayList<Interval>();var cursor=start;var rules=schedule.zone().getRules();
        while(cursor.isBefore(end)) {
            var transition=rules.nextTransition(cursor);
            var segmentEnd=transition==null?end:min(end,transition.getInstant());
            var offset=rules.getOffset(cursor);
            var first=cursor.atOffset(offset).toLocalDate();
            var last=segmentEnd.minusNanos(1).atOffset(offset).toLocalDate();
            for(var date=first;!date.isAfter(last);date=date.plusDays(1)) {
                for(var slot:schedule.slots()) {
                    if(date.getDayOfWeek().getValue()!=slot.weekday() || slot.validFrom()!=null && date.isBefore(slot.validFrom()) ||
                        slot.validTo()!=null && date.isAfter(slot.validTo())) continue;
                    var localStart=date.atStartOfDay().plusMinutes(slot.startMinute()).toInstant(offset);
                    var localEnd=date.atStartOfDay().plusMinutes(slot.endMinute()).toInstant(offset);
                    var clippedStart=max(cursor,localStart);var clippedEnd=min(segmentEnd,localEnd);
                    if(clippedStart.isBefore(clippedEnd)) result.add(new Interval(clippedStart,clippedEnd));
                }
            }
            cursor=segmentEnd;
        }
        return merge(result);
    }
    private static List<Interval> merge(List<Interval> intervals) {
        var sorted=intervals.stream().sorted(Comparator.comparing(Interval::start).thenComparing(Interval::end)).toList();
        var merged=new ArrayList<Interval>();
        for(var next:sorted) {
            if(merged.isEmpty() || next.start().isAfter(merged.get(merged.size()-1).end())) merged.add(next);
            else {var old=merged.remove(merged.size()-1);merged.add(new Interval(old.start(),max(old.end(),next.end())));}
        }
        return merged;
    }
    private static List<Interval> intersection(List<Interval> left,List<Interval> right) {
        var result=new ArrayList<Interval>();int i=0,j=0;
        while(i<left.size() && j<right.size()) {
            var a=left.get(i);var b=right.get(j);var start=max(a.start(),b.start());var end=min(a.end(),b.end());
            if(start.isBefore(end)) result.add(new Interval(start,end));
            int comparison=a.end().compareTo(b.end());if(comparison<=0)i++;if(comparison>=0)j++;
        }
        return result;
    }
    private static BigDecimal seconds(Duration duration){return BigDecimal.valueOf(duration.getSeconds()).add(BigDecimal.valueOf(duration.getNano(),9));}
    private static Instant min(Instant a,Instant b){return a.isBefore(b)?a:b;}
    private static Instant max(Instant a,Instant b){return a.isAfter(b)?a:b;}
}
