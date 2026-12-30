package com.competitionpartner.modules.matching.domain;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** Internal, authorized time facts. No current profile/API is made public by these values. */
public final class TimeMatch {
    private TimeMatch() {}
    public enum State { KNOWN, ASYNC, UNKNOWN_WINDOW, EXPIRED, UNKNOWN_REQUIREMENT, UNKNOWN_ASYNC, UNKNOWN_AVAILABILITY }
    public record Slot(int weekday,int startMinute,int endMinute,LocalDate validFrom,LocalDate validTo) {
        public Slot {
            if(weekday<1 || weekday>7 || startMinute<0 || startMinute>=endMinute || endMinute>1440)
                throw new IllegalArgumentException("Invalid weekly interval; split overnight slots");
            if(validFrom!=null && (validFrom.getYear()<1000 || validFrom.getYear()>9999) ||
               validTo!=null && (validTo.getYear()<1000 || validTo.getYear()>9999) ||
               validFrom!=null && validTo!=null && validFrom.isAfter(validTo))
                throw new IllegalArgumentException("Invalid inclusive validity dates");
            var first=validFrom==null?LocalDate.of(1000,1,1):validFrom;
            var last=validTo==null?LocalDate.of(9999,12,31):validTo;
            if(first.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(weekday))).isAfter(last))
                throw new IllegalArgumentException("Validity range does not contain selected weekday");
        }
    }
    public record Schedule(ZoneId zone,List<Slot> slots) {
        public Schedule {
            Objects.requireNonNull(zone);
            if(!ZoneId.getAvailableZoneIds().contains(zone.getId())) throw new IllegalArgumentException("IANA zone required");
            slots=List.copyOf(slots);
            if(slots.size()>28) throw new IllegalArgumentException("At most 28 weekly slots");
        }
    }
    public record Requirement(BigDecimal weeklyHours,boolean hardMinimum,Boolean synchronousRequired,
                              Boolean leftAcceptsAsync,Boolean rightAcceptsAsync) {
        public Requirement {
            if(weeklyHours!=null && weeklyHours.signum()<=0) throw new IllegalArgumentException("Positive weekly hours required");
            if(Boolean.FALSE.equals(synchronousRequired) && (hardMinimum || weeklyHours!=null))
                throw new IllegalArgumentException("No-sync requirement conflicts with common hours");
        }
    }
    public record Request(Instant evaluatedAt,Instant recruitmentDeadline,Instant registrationDeadline,
                          Schedule left,Schedule right,Requirement requirement) {
        public Request {
            Objects.requireNonNull(evaluatedAt);Objects.requireNonNull(requirement);
            for(var time:Arrays.asList(evaluatedAt,recruitmentDeadline,registrationDeadline)) {
                if(time!=null && (time.isBefore(Instant.parse("1000-01-01T00:00:00Z")) || !time.isBefore(Instant.parse("+10000-01-01T00:00:00Z"))))
                    throw new IllegalArgumentException("Time outside supported database calendar");
            }
        }
    }
    public record Interval(Instant start,Instant end) {
        public Interval {if(start==null || end==null || !start.isBefore(end)) throw new IllegalArgumentException("Nonempty half-open interval required");}
    }
    public record Result(State state,Instant windowStart,Instant windowEnd,BigDecimal overlapHours,
                         BigDecimal weeklyOverlapHours,BigDecimal timeFeature,RuleMatch.HardState hardState) {}
}
