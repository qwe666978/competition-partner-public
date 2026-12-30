package com.competitionpartner;

import com.competitionpartner.modules.matching.service.SportTimeMatchingService;
import com.competitionpartner.modules.matching.mapper.SportAsyncPreferenceMapper;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.team.dto.PositionTimeDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.user.mapper.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SportAsyncTimeFeatureTest {
    final PositionTimeMapper rules=mock(PositionTimeMapper.class);
    final TeamScheduleMapper schedules=mock(TeamScheduleMapper.class);
    final SportTimeConsentMapper time=mock(SportTimeConsentMapper.class);
    final SportTimeProfileMapper profiles=mock(SportTimeProfileMapper.class);
    final SportAsyncPreferenceMapper prefs=mock(SportAsyncPreferenceMapper.class);
    final SportTimeMatchingService service=new SportTimeMatchingService(rules,schedules,time,profiles,prefs);
    final Instant now=Instant.parse("2026-11-11T10:00:00Z"),end=now.plusSeconds(86400);
    @BeforeEach void setup(){when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.NOT_REQUIRED,null,false));when(prefs.submitted(2)).thenReturn(List.of("ASYNC"));when(time.permitted(4)).thenReturn(1);when(prefs.permitted(4)).thenReturn(true);when(prefs.personal(4)).thenReturn(List.of("ASYNC"));}
    BigDecimal read(){return service.feature(4,2,3,HardState.PASS,now,end,end);}
    @Test void mutualExplicitAsyncIsOneWithoutAnyScheduleRead(){assertEquals(BigDecimal.ONE,read());verifyNoInteractions(schedules,profiles);}
    @Test void hardNoSyncPassDoesNotReadConsentOrPreferences(){assertEquals(HardState.PASS,service.check(4,2,3,HardState.UNKNOWN,now,end,end).state());verifyNoInteractions(prefs,time,schedules,profiles);}
    @Test void projectMustPassBeforeReadingRequirementsOrPreferences(){for(var p:List.of(HardState.FAIL,HardState.UNKNOWN))assertNull(service.feature(4,2,3,p,now,end,end));verifyNoInteractions(rules,prefs,time,schedules,profiles);}
    @Test void unknownRequirementDoesNotReadAsyncDeclarations(){when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.UNKNOWN,null,false));assertNull(read());verifyNoInteractions(prefs,time,schedules,profiles);}
    @Test void requiredWithoutHoursCannotBorrowAsyncAcceptance(){when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.REQUIRED,null,false));assertNull(read());verifyNoInteractions(prefs,time,schedules,profiles);}
    @Test void missingTeamAcceptanceNeverReadsPrivateOrConsents(){for(var codes:List.of(List.<String>of(),List.of("STRUCTURED"),List.of("ASYNC","INVALID"),List.of("ASYNC","ASYNC"))){when(prefs.submitted(2)).thenReturn(codes);assertNull(read());}verify(prefs,never()).permitted(anyLong());verify(prefs,never()).personal(anyLong());verifyNoInteractions(time,schedules,profiles);}
    @Test void timeGrantIsIndependentAndPrecedesPrivatePreferenceReads(){when(time.permitted(4)).thenReturn(0);assertNull(read());verify(prefs,never()).permitted(anyLong());verify(prefs,never()).personal(anyLong());verifyNoInteractions(schedules,profiles);}
    @Test void preferenceGrantIsIndependentlyRequired(){when(prefs.permitted(4)).thenReturn(false);assertNull(read());verify(prefs,never()).personal(anyLong());verifyNoInteractions(schedules,profiles);}
    @Test void personalMissingOrMalformedAcceptanceIsMissingNotZero(){for(var codes:List.of(List.<String>of(),List.of("FLEXIBLE"),List.of("ASYNC","INVALID"),List.of("ASYNC","ASYNC"))){when(prefs.personal(4)).thenReturn(codes);assertNull(read());}verifyNoInteractions(schedules,profiles);}
    @Test void otherValidPreferencesDoNotInvalidateExplicitAsync(){when(prefs.submitted(2)).thenReturn(List.of("ASYNC","STRUCTURED"));when(prefs.personal(4)).thenReturn(List.of("FLEXIBLE","ASYNC"));assertEquals(BigDecimal.ONE,read());}
    @Test void unknownOrExpiredWindowDoesNotReadAnyPreferenceOrSchedule(){assertNull(service.feature(4,2,3,HardState.PASS,now,null,end));assertNull(service.feature(4,2,3,HardState.PASS,now,end,null));assertNull(service.feature(4,2,3,HardState.PASS,end,end,end));verifyNoInteractions(prefs,time,schedules,profiles);}
    @Test void invalidNoSyncRuleCannotBecomeOne(){when(rules.submitted(2,3)).thenReturn(new Rule(SyncMode.NOT_REQUIRED,BigDecimal.ONE,false));assertNull(read());verifyNoInteractions(prefs,time,schedules,profiles);}
}
