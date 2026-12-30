package com.competitionpartner;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.service.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SportHardFilterTest {
    final SportProjectMatchingService projects=mock(SportProjectMatchingService.class);
    final SportVenueMatchingService venues=mock(SportVenueMatchingService.class);
    final SportPositionMatchingService positions=mock(SportPositionMatchingService.class);
    final SportLevelMatchingService levels=mock(SportLevelMatchingService.class);
    final SportTimeMatchingService times=mock(SportTimeMatchingService.class);
    final SportHardFilter filter=new SportHardFilter(projects,venues,positions,levels,times);
    final List<String> codes=List.of("SPORT_PROJECT","SPORT_VENUE","SPORT_POSITION","SPORT_LEVEL","SPORT_TIME",
        "SPORTS_OTHER_CONDITIONS","OFFICIAL_ELIGIBILITY");
    final Instant now=Instant.parse("2026-12-09T03:00:00Z"),close=now.plusSeconds(86400);

    void states(int changed,HardState state) {
        var project=changed==0?state:HardState.PASS;
        when(projects.check(1,2)).thenReturn(new HardCheck(codes.get(0),project));
        when(venues.check(1,2,project)).thenReturn(new HardCheck(codes.get(1),changed==1?state:HardState.PASS));
        when(positions.check(1,2,3,project)).thenReturn(new HardCheck(codes.get(2),changed==2?state:HardState.PASS));
        when(levels.check(1,2,3,project)).thenReturn(new HardCheck(codes.get(3),changed==3?state:HardState.PASS));
        when(times.check(1,2,3,project,now,close,close)).thenReturn(new HardCheck(codes.get(4),changed==4?state:HardState.PASS));
        clearInvocations(projects,venues,positions,levels,times);
    }
    List<HardCheck> read(){return filter.check(1,2,3,now,close,close);}
    void calls(int count,HardState project) {
        var ordered=inOrder(projects,venues,positions,levels,times);
        ordered.verify(projects).check(1,2);
        if(count>1)ordered.verify(venues).check(1,2,project);
        if(count>2)ordered.verify(positions).check(1,2,3,project);
        if(count>3)ordered.verify(levels).check(1,2,3,project);
        if(count>4)ordered.verify(times).check(1,2,3,project,now,close,close);
        verifyNoMoreInteractions(projects,venues,positions,levels,times);
    }
    void noScore(List<HardCheck> checks,Group expected){
        var r=new RuleMatchingEngine().evaluate(new Input(Domain.SPORTS,true,checks,Map.of()));
        assertEquals(expected,r.group());assertNull(r.rawScore());assertNull(r.displayScore());
        assertEquals(0,r.coverage().signum());assertTrue(r.supportingReasons().isEmpty());
    }
    @ParameterizedTest @ValueSource(ints={0,1,2,3,4})
    void eachKnownFailureStopsEveryLaterCallAndKeepsTheirStateUnknown(int failed) {
        states(failed,HardState.FAIL);var r=read();assertEquals(codes,r.stream().map(HardCheck::code).toList());
        for(int i=0;i<r.size();i++)assertEquals(i<failed?HardState.PASS:i==failed?HardState.FAIL:HardState.UNKNOWN,r.get(i).state());
        calls(failed+1,failed==0?HardState.FAIL:HardState.PASS);noScore(r,Group.EXCLUDED);
    }
    @ParameterizedTest @ValueSource(ints={0,1,2,3,4})
    void unknownIsNotFailureAndDoesNotSkipLaterIndependentChecks(int unknown) {
        states(unknown,HardState.UNKNOWN);var r=read();
        assertEquals(HardState.UNKNOWN,r.get(unknown).state());
        for(int i=0;i<5;i++)if(i!=unknown)assertEquals(HardState.PASS,r.get(i).state());
        calls(5,unknown==0?HardState.UNKNOWN:HardState.PASS);noScore(r,Group.NEEDS_CONFIRMATION);
    }
    @Test void completedImplementedChecksNeverInventOfficialEligibilityOrScore() {
        states(-1,HardState.PASS);var r=read();calls(5,HardState.PASS);
        assertEquals(codes,r.stream().map(HardCheck::code).toList());
        assertEquals(HardState.UNKNOWN,r.get(5).state());assertEquals(HardState.UNKNOWN,r.get(6).state());
        noScore(r,Group.NEEDS_CONFIRMATION);assertThrows(UnsupportedOperationException.class,()->r.clear());
    }
    @Test void laterFailureStillExcludesWhenEarlierConditionUnknown() {
        states(1,HardState.UNKNOWN);when(positions.check(1,2,3,HardState.PASS)).thenReturn(new HardCheck("SPORT_POSITION",HardState.FAIL));
        clearInvocations(projects,venues,positions,levels,times);var r=read();
        assertEquals(HardState.UNKNOWN,r.get(1).state());assertEquals(HardState.FAIL,r.get(2).state());
        assertEquals(HardState.UNKNOWN,r.get(3).state());calls(3,HardState.PASS);noScore(r,Group.EXCLUDED);
    }
}
