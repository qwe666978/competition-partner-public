package com.competitionpartner.modules.matching;

import com.competitionpartner.modules.matching.domain.TimeMatch.*;
import com.competitionpartner.modules.matching.domain.RuleMatch;
import com.competitionpartner.modules.matching.service.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CommonTimeCalculatorTest {
    private final CommonTimeCalculator calculator=new CommonTimeCalculator();
    private static final Instant MONDAY=Instant.parse("2026-11-16T00:00:00Z");
    private static BigDecimal d(String n){return new BigDecimal(n);}
    private static void equal(String n,BigDecimal value){assertEquals(0,d(n).compareTo(value));}
    private static Slot slot(int day,int from,int to){return new Slot(day,from,to,null,null);}
    private static Schedule schedule(String zone,Slot... slots){return new Schedule(ZoneId.of(zone),List.of(slots));}
    private static Requirement sync(String hours,boolean hard){return new Requirement(hours==null?null:d(hours),hard,true,null,null);}
    private Result evaluate(Instant start,Instant end,Schedule a,Schedule b,Requirement requirement){return calculator.evaluate(new Request(start,end,end,a,b,requirement));}
    @Test void capsAtTwentyEightActualDaysAndComputesWeeklyHours(){
        var a=schedule("UTC",slot(1,600,720));
        var r=evaluate(MONDAY,MONDAY.plus(Duration.ofDays(50)),a,a,sync("2",true));
        assertEquals(MONDAY.plus(Duration.ofDays(28)),r.windowEnd());equal("8",r.overlapHours());equal("2",r.weeklyOverlapHours());equal("1",r.timeFeature());assertEquals(RuleMatch.HardState.PASS,r.hardState());
    }
    @Test void partialWeekUsesActualWindowLength(){
        var a=schedule("UTC",slot(1,600,720));
        var r=evaluate(MONDAY,MONDAY.plus(Duration.ofHours(84)),a,a,sync("4",true));
        equal("2",r.overlapHours());equal("4",r.weeklyOverlapHours());equal("1",r.timeFeature());
    }
    @Test void earlierOfBothDeadlinesClipsTheWindow(){
        var a=schedule("UTC",slot(1,600,720));
        var r=calculator.evaluate(new Request(MONDAY,MONDAY.plus(Duration.ofHours(11)),MONDAY.plus(Duration.ofDays(9)),a,a,sync("1",false)));
        assertEquals(MONDAY.plus(Duration.ofHours(11)),r.windowEnd());equal("1",r.overlapHours());
        var opposite=calculator.evaluate(new Request(MONDAY,MONDAY.plus(Duration.ofDays(9)),MONDAY.plus(Duration.ofHours(11)),a,a,sync("1",false)));
        assertEquals(r,opposite);
    }
    @Test void sameTotalWeeklyHoursWithoutIntersectionIsKnownZero(){
        var r=evaluate(MONDAY,MONDAY.plus(Duration.ofDays(28)),schedule("UTC",slot(1,600,720)),schedule("UTC",slot(1,720,840)),sync("2",false));
        equal("0",r.overlapHours());equal("0",r.timeFeature());assertEquals(State.KNOWN,r.state());assertEquals(RuleMatch.HardState.PASS,r.hardState());
    }
    @Test void hardMinimumFailsForKnownInsufficientCommonHours(){
        var r=evaluate(MONDAY,MONDAY.plus(Duration.ofDays(28)),schedule("UTC",slot(1,600,720)),schedule("UTC",slot(1,660,720)),sync("2",true));
        equal("1",r.weeklyOverlapHours());equal(".5",r.timeFeature());assertEquals(RuleMatch.HardState.FAIL,r.hardState());
    }
    @Test void mergesDuplicateOverlappingAndAdjacentIntervalsBeforeCounting(){
        var a=schedule("UTC",slot(1,600,660),slot(1,630,720),slot(1,600,660),slot(1,720,780));
        var r=evaluate(MONDAY,MONDAY.plus(Duration.ofDays(7)),a,schedule("UTC",slot(1,600,780)),sync("3",true));
        equal("3",r.overlapHours());equal("1",r.timeFeature());
    }
    @Test void clippingByValidityDoesNotShortenTheWindowDenominator(){
        var date=LocalDate.of(2026,11,16);var a=schedule("UTC",new Slot(1,600,720,date,date));
        var r=evaluate(MONDAY,MONDAY.plus(Duration.ofDays(28)),a,a,sync("2",false));
        equal("2",r.overlapHours());equal(".5",r.weeklyOverlapHours());equal(".25",r.timeFeature());
    }
    @Test void validityIsInclusiveAndInterpretedInEachProfilesLocalZone(){
        var date=LocalDate.of(2026,11,16);
        var a=schedule("Asia/Shanghai",new Slot(1,60,120,date,date));
        var b=schedule("UTC",new Slot(7,1020,1080,date.minusDays(1),date.minusDays(1)));
        var r=evaluate(Instant.parse("2026-11-15T00:00:00Z"),Instant.parse("2026-11-22T00:00:00Z"),a,b,sync("1",true));
        equal("1",r.overlapHours());
    }
    @Test void datesOutsideTheWindowAreKnownZeroRatherThanMissing(){
        var date=LocalDate.of(2026,12,7);var a=schedule("UTC",new Slot(1,600,720,date,date));
        var r=evaluate(MONDAY,MONDAY.plus(Duration.ofDays(7)),a,a,sync("2",true));
        assertEquals(State.KNOWN,r.state());equal("0",r.overlapHours());assertEquals(RuleMatch.HardState.FAIL,r.hardState());
    }
    @Test void overnightSplitAcrossWeekBoundaryMatchesActualUtcTimes(){
        var a=schedule("Asia/Shanghai",slot(7,1410,1440),slot(1,0,30));
        var b=schedule("UTC",slot(7,930,990));
        var r=evaluate(Instant.parse("2026-11-15T00:00:00Z"),Instant.parse("2026-11-22T00:00:00Z"),a,b,sync("1",true));equal("1",r.overlapHours());
    }
    @Test void springGapDoesNotInventMissingTime(){
        var date=LocalDate.of(2026,3,8);var a=schedule("America/New_York",new Slot(7,60,240,date,date));
        var r=evaluate(Instant.parse("2026-03-08T00:00:00Z"),Instant.parse("2026-03-15T00:00:00Z"),a,a,sync("2",true));equal("2",r.overlapHours());
        var boundary=evaluate(Instant.parse("2026-03-08T07:00:00Z"),Instant.parse("2026-03-15T00:00:00Z"),a,a,sync("2",false));equal("1",boundary.overlapHours());
    }
    @Test void intervalEntirelyInsideSpringGapHasKnownZeroTime(){
        var date=LocalDate.of(2026,3,8);var a=schedule("America/New_York",new Slot(7,120,180,date,date));
        var r=evaluate(Instant.parse("2026-03-08T00:00:00Z"),Instant.parse("2026-03-15T00:00:00Z"),a,a,sync("1",true));equal("0",r.overlapHours());
    }
    @Test void fallOverlapCountsBothRealOccurrencesWithoutDuplicatingThem(){
        var date=LocalDate.of(2026,11,1);var s=new Slot(7,60,120,date,date);var a=schedule("America/New_York",s,s);
        var r=evaluate(Instant.parse("2026-11-01T00:00:00Z"),Instant.parse("2026-11-08T00:00:00Z"),a,a,sync("2",true));equal("2",r.overlapHours());
    }
    @Test void repeatedLocalHourCanIntersectOnlyOneUtcOccurrence(){
        var date=LocalDate.of(2026,11,1);var a=schedule("America/New_York",new Slot(7,60,120,date,date));
        var b=schedule("UTC",new Slot(7,300,360,date,date));
        var r=evaluate(Instant.parse("2026-11-01T00:00:00Z"),Instant.parse("2026-11-08T00:00:00Z"),a,b,sync("1",true));equal("1",r.overlapHours());
    }
    @Test void handlesHalfHourDaylightSavingChanges(){
        var date=LocalDate.of(2026,10,4);var a=schedule("Australia/Lord_Howe",new Slot(7,90,180,date,date));
        var r=evaluate(Instant.parse("2026-10-03T00:00:00Z"),Instant.parse("2026-10-10T00:00:00Z"),a,a,sync("1",true));equal("1",r.overlapHours());
    }
    @Test void skippedCalendarDateDoesNotGenerateTwentyFourHours(){
        var date=LocalDate.of(2011,12,30);var a=schedule("Pacific/Apia",new Slot(5,0,1440,date,date));
        var r=evaluate(Instant.parse("2011-12-29T00:00:00Z"),Instant.parse("2012-01-05T00:00:00Z"),a,a,sync("1",false));equal("0",r.overlapHours());
    }
    @Test void exactDeadlineExpiresEvenWhenOtherDeadlineIsUnknown(){
        var r=calculator.evaluate(new Request(MONDAY,MONDAY,null,null,null,sync("1",true)));
        assertEquals(State.EXPIRED,r.state());assertEquals(RuleMatch.HardState.FAIL,r.hardState());assertNull(r.timeFeature());
    }
    @Test void unknownDeadlineIsNotAnAssumedTwentyEightDayWindow(){
        var r=calculator.evaluate(new Request(MONDAY,null,MONDAY.plusSeconds(1),null,null,sync("1",false)));
        assertEquals(State.UNKNOWN_WINDOW,r.state());assertEquals(RuleMatch.HardState.UNKNOWN,r.hardState());
    }
    @Test void missingAvailabilityIsUnknownAndHardRequirementRemainsUnknown(){
        var a=schedule("UTC",slot(1,600,720));var r=evaluate(MONDAY,MONDAY.plusSeconds(3600),a,schedule("UTC"),sync("1",true));
        assertEquals(State.UNKNOWN_AVAILABILITY,r.state());assertEquals(RuleMatch.HardState.UNKNOWN,r.hardState());assertNull(r.overlapHours());
        var soft=evaluate(MONDAY,MONDAY.plusSeconds(3600),null,a,sync("1",false));assertEquals(RuleMatch.HardState.PASS,soft.hardState());assertNull(soft.timeFeature());
    }
    @Test void unknownRequiredHoursAndSyncPreferenceDoNotGiveFullCredit(){
        var a=schedule("UTC",slot(1,600,720));
        assertEquals(State.UNKNOWN_REQUIREMENT,evaluate(MONDAY,MONDAY.plusSeconds(3600),a,a,sync(null,true)).state());
        var r=evaluate(MONDAY,MONDAY.plusSeconds(3600),a,a,new Requirement(d("1"),false,null,null,null));assertNull(r.timeFeature());
    }
    @Test void asynchronousFullCreditRequiresBothExplicitChoicesAndNoSyncRequirement(){
        var r=evaluate(MONDAY,MONDAY.plusSeconds(3600),null,null,new Requirement(null,false,false,true,true));
        for(Boolean right:Arrays.asList(null,false)) {
            var unknown=evaluate(MONDAY,MONDAY.plusSeconds(3600),null,null,new Requirement(null,false,false,true,right));
            assertEquals(State.UNKNOWN_ASYNC,unknown.state());assertNull(unknown.timeFeature());
        }
        assertEquals(State.ASYNC,r.state());equal("1",r.timeFeature());assertNull(r.overlapHours());
        var unknown=evaluate(MONDAY,MONDAY.plusSeconds(3600),null,null,new Requirement(null,false,false,true,null));assertEquals(State.UNKNOWN_ASYNC,unknown.state());assertNull(unknown.timeFeature());
    }
    @Test void hardComparisonUsesExactDurationBeforeRoundingHours(){
        var a=schedule("UTC",slot(1,600,720));var end=MONDAY.plus(Duration.ofDays(7)).plusNanos(1);
        var r=evaluate(MONDAY,end,a,a,sync("2",true));assertEquals(RuleMatch.HardState.FAIL,r.hardState());assertTrue(r.weeklyOverlapHours().compareTo(d("2"))<0);
    }
    @Test void halfOpenWindowClipsNanosecondsAndDoesNotCountAtTheEnd(){
        var start=MONDAY.plus(Duration.ofHours(10)).plusNanos(1);var end=MONDAY.plus(Duration.ofHours(11));var a=schedule("UTC",slot(1,600,660));
        var r=evaluate(start,end,a,a,sync("168",true));equal("168",r.weeklyOverlapHours());assertEquals(RuleMatch.HardState.PASS,r.hardState());assertTrue(r.overlapHours().compareTo(d("1"))<0);
    }
    @Test void resultsAreSymmetricAndInputCollectionsAreDefensive(){
        var slots=new ArrayList<>(List.of(slot(1,600,720)));var a=new Schedule(ZoneId.of("UTC"),slots);slots.clear();
        var b=schedule("Asia/Shanghai",slot(1,1020,1080));var end=MONDAY.plus(Duration.ofDays(7));
        assertEquals(evaluate(MONDAY,end,a,b,sync("1",true)),evaluate(MONDAY,end,b,a,sync("1",true)));
        assertThrows(UnsupportedOperationException.class,()->a.slots().clear());
    }
    @Test void rejectsMalformedSlotsDatesZonesAndConflictingRequirements(){
        assertThrows(IllegalArgumentException.class,()->slot(0,1,2));assertThrows(IllegalArgumentException.class,()->slot(1,1430,30));
        assertThrows(IllegalArgumentException.class,()->slot(1,0,1441));assertThrows(IllegalArgumentException.class,()->new Slot(1,0,10,LocalDate.of(2026,2,2),LocalDate.of(2026,2,1)));
        assertThrows(IllegalArgumentException.class,()->new Schedule(ZoneOffset.ofHours(8),List.of()));
        assertThrows(IllegalArgumentException.class,()->new Schedule(ZoneId.of("UTC"),Collections.nCopies(29,slot(1,0,1))));
        assertThrows(IllegalArgumentException.class,()->sync("0",false));assertThrows(IllegalArgumentException.class,()->new Requirement(null,true,false,true,true));
        assertThrows(IllegalArgumentException.class,()->new Request(Instant.MIN,null,null,null,null,new Requirement(null,false,false,true,true)));
        assertThrows(IllegalArgumentException.class,()->new Slot(2,0,10,LocalDate.of(2026,11,16),LocalDate.of(2026,11,16)));
    }
    @Test void realTimeFeatureAndHardOutcomeFeedTheExistingKernel(){
        var a=schedule("UTC",slot(1,600,720));var time=evaluate(MONDAY,MONDAY.plus(Duration.ofDays(28)),a,a,sync("2",true));
        var features=new EnumMap<RuleMatch.Feature,BigDecimal>(RuleMatch.Feature.class);features.put(RuleMatch.Feature.SKILL,BigDecimal.ONE);features.put(RuleMatch.Feature.TIME,time.timeFeature());
        var r=new RuleMatchingEngine().evaluate(new RuleMatch.Input(RuleMatch.Domain.TECHNOLOGY,true,List.of(new RuleMatch.HardCheck("COMMON_TIME",time.hardState())),features));
        assertEquals(RuleMatch.Group.RANKED,r.group());equal("60",r.rawScore());
    }
}
