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
class SportTimeMatchingTest {
    PositionTimeMapper rules=mock(PositionTimeMapper.class);TeamScheduleMapper schedules=mock(TeamScheduleMapper.class);
    SportTimeConsentMapper consents=mock(SportTimeConsentMapper.class);SportTimeProfileMapper profiles=mock(SportTimeProfileMapper.class);
    SportTimeMatchingService service=new SportTimeMatchingService(rules,schedules,consents,profiles,mock(com.competitionpartner.modules.matching.mapper.SportAsyncPreferenceMapper.class));
    final Instant now=Instant.parse("2026-11-09T00:00:00Z"),end=now.plusSeconds(28*86400);
    @BeforeEach void setup(){when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.REQUIRED,new BigDecimal("2"),true));when(schedules.submittedZone(2)).thenReturn("Etc/UTC");when(schedules.submittedSlots(2)).thenReturn(List.of(new Slot(1,600,720,null,null)));}
    HardState check(){return service.check(4,2,3,HardState.PASS,now,end,end).state();}
    void ready(int from,int to){when(consents.permitted(4)).thenReturn(1);when(profiles.zone(4)).thenReturn("Etc/UTC");when(profiles.slots(4)).thenReturn(List.of(new SportTimeProfileMapper.Slot(1,from,to,null,null)));}
    @Test void unknownDoesNotReadPrivateTime(){when(rules.submitted(2,3)).thenReturn(null);assertEquals(HardState.UNKNOWN,check());verifyNoInteractions(consents,profiles,schedules);}
    @Test void noSyncPassDoesNotReadAndDoesNotInferAsyncAcceptance(){when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.NOT_REQUIRED,null,false));assertEquals(HardState.PASS,check());verifyNoInteractions(consents,profiles,schedules);}
    @Test void optionalRequirementDoesNotReadOrScore(){when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.REQUIRED,new BigDecimal("2"),false));assertEquals(HardState.UNKNOWN,check());verifyNoInteractions(consents,profiles,schedules);}
    @Test void projectNotPassDoesNotReadPermissionOrTime(){for(var p:new HardState[]{HardState.UNKNOWN,HardState.FAIL})assertEquals(HardState.UNKNOWN,service.check(4,2,3,p,now,end,end).state());verifyNoInteractions(consents,profiles);}
    @Test void ungrantedNeverReadsPersonalTime(){assertEquals(HardState.UNKNOWN,check());verifyNoInteractions(profiles);}
    @Test void missingTeamTimeDoesNotReadPrivateTime(){when(schedules.submittedZone(2)).thenReturn(null);assertEquals(HardState.UNKNOWN,check());verifyNoInteractions(profiles,consents);}
    @Test void exactMinimumIsPassAndUnderIsFail(){ready(600,720);assertEquals(HardState.PASS,check());ready(600,705);assertEquals(HardState.FAIL,check());}
    @Test void emptyTimeIsUnknownRatherThanZero(){ready(600,720);when(profiles.slots(4)).thenReturn(List.of());assertEquals(HardState.UNKNOWN,check());}
    @Test void invalidZoneIsUnknown(){ready(600,720);when(profiles.zone(4)).thenReturn("bad-zone");assertEquals(HardState.UNKNOWN,check());}
    @Test void usesActualDeadlineWindowWithoutShrinkingToValidityDates(){ready(600,720);assertEquals(HardState.PASS,service.check(4,2,3,HardState.PASS,now,now.plusSeconds(7*86400),end).state());when(profiles.slots(4)).thenReturn(List.of(new SportTimeProfileMapper.Slot(1,600,720,"2026-11-09","2026-11-09")));assertEquals(HardState.FAIL,check());}
    @Test void missingOrExpiredDeadlinePreventsPrivateRead(){assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS,now,null,end).state());assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS,now,now,end).state());verifyNoInteractions(consents,profiles);}
}
