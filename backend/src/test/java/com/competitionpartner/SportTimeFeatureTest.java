package com.competitionpartner;

import com.competitionpartner.modules.matching.service.SportTimeMatchingService;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.team.dto.PositionTimeDtos.*;
import com.competitionpartner.modules.team.dto.TeamScheduleDtos.Slot;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.user.mapper.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SportTimeFeatureTest {
    final PositionTimeMapper rules=mock(PositionTimeMapper.class);
    final TeamScheduleMapper schedules=mock(TeamScheduleMapper.class);
    final SportTimeConsentMapper consents=mock(SportTimeConsentMapper.class);
    final SportTimeProfileMapper profiles=mock(SportTimeProfileMapper.class);
    final SportTimeMatchingService service=new SportTimeMatchingService(rules,schedules,consents,profiles,mock(com.competitionpartner.modules.matching.mapper.SportAsyncPreferenceMapper.class));
    final Instant now=Instant.parse("2026-11-09T00:00:00Z"),end=now.plusSeconds(28*86400);
    @BeforeEach void setup(){
        when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.REQUIRED,new BigDecimal("2"),false));
        when(schedules.submittedZone(2)).thenReturn("Etc/UTC");when(schedules.submittedSlots(2)).thenReturn(List.of(new Slot(1,600,720,null,null)));
        when(consents.permitted(4)).thenReturn(1);when(profiles.zone(4)).thenReturn("Etc/UTC");
        when(profiles.slots(4)).thenReturn(List.of(new SportTimeProfileMapper.Slot(1,660,720,null,null)));
    }
    BigDecimal read(){return service.feature(4,2,3,HardState.PASS,now,end,end);}
    void same(String expected){assertEquals(0,new BigDecimal(expected).compareTo(read()));}
    @Test void partialWeeklyIntersectionIsTheActualRatio(){same("0.5");}
    @Test void realNonOverlappingSlotsAreKnownZero(){when(profiles.slots(4)).thenReturn(List.of(new SportTimeProfileMapper.Slot(1,780,840,null,null)));same("0");}
    @Test void ratioCapsAtOneWithoutAnArtificialMinimum(){when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.REQUIRED,BigDecimal.ONE,false));when(profiles.slots(4)).thenReturn(List.of(new SportTimeProfileMapper.Slot(1,600,720,null,null)));same("1");}
    @Test void hardFailureIsNotScoredAsAPartialMatch(){
        when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.REQUIRED,new BigDecimal("2"),true));
        assertEquals(HardState.FAIL,service.check(4,2,3,HardState.PASS,now,end,end).state());assertNull(read());
    }
    @Test void unknownOrFailedProjectReadsNothingElse(){
        for(var project:List.of(HardState.UNKNOWN,HardState.FAIL))assertNull(service.feature(4,2,3,project,now,end,end));
        verifyNoInteractions(rules,schedules,consents,profiles);
    }
    @Test void revokedGrantPrecedesEveryPrivateRead(){when(consents.permitted(4)).thenReturn(0);assertNull(read());verifyNoInteractions(profiles);}
    @Test void absentUnknownAndNoSyncRulesNeverInferAsyncOne(){
        when(rules.submitted(2,3)).thenReturn(null);assertNull(read());
        for(var mode:List.of(SyncMode.UNKNOWN,SyncMode.NOT_REQUIRED)){when(rules.submitted(2,3)).thenReturn(new Rule(mode,null,false));assertNull(read());}
        verifyNoInteractions(schedules,consents,profiles);
    }
    @Test void requiredWithoutHoursIsMissingAndDoesNotReadSchedules(){
        when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.REQUIRED,null,false));assertNull(read());verifyNoInteractions(schedules,consents,profiles);
    }
    @Test void emptyPersonalScheduleIsMissingNotKnownZero(){when(profiles.slots(4)).thenReturn(List.of());assertNull(read());}
    @Test void absentTeamScheduleNeverReadsPermissionOrPrivateTime(){when(schedules.submittedZone(2)).thenReturn(null);assertNull(read());verifyNoInteractions(consents,profiles);}
    @Test void invalidZoneIsMissingRatherThanAConfidentRatio(){when(profiles.zone(4)).thenReturn("bad-zone");assertNull(read());}
    @Test void validityDatesClipIntersectionWithoutShrinkingDenominator(){
        when(profiles.slots(4)).thenReturn(List.of(new SportTimeProfileMapper.Slot(1,600,720,"2026-11-09","2026-11-09")));same("0.25");
    }
    @Test void actualDeadlineWindowIsUsedForWeeklyAverage(){
        when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.REQUIRED,new BigDecimal("8"),false));
        when(profiles.slots(4)).thenReturn(List.of(new SportTimeProfileMapper.Slot(1,600,720,null,null)));
        var shortened=now.plusSeconds(84*3600);assertEquals(0,new BigDecimal("0.5").compareTo(service.feature(4,2,3,HardState.PASS,now,shortened,end)));
    }
    @Test void crossZoneIntersectionUsesRealTimeline(){
        when(profiles.zone(4)).thenReturn("America/New_York");when(profiles.slots(4)).thenReturn(List.of(new SportTimeProfileMapper.Slot(1,300,360,null,null)));same("0.5");
    }
}
