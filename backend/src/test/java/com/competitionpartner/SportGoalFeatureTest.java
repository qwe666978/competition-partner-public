package com.competitionpartner;

import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.matching.mapper.SportGoalFeatureMapper;
import com.competitionpartner.modules.matching.service.SportGoalMatchingService;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SportGoalFeatureTest {
    final SportGoalFeatureMapper facts=mock(SportGoalFeatureMapper.class);
    final SportGoalMatchingService service=new SportGoalMatchingService(facts);
    @BeforeEach void setup(){when(facts.submitted(2)).thenReturn(List.of("LEARNING","AWARD"));when(facts.permitted(4)).thenReturn(true);when(facts.personal(4)).thenReturn(List.of("LEARNING","PORTFOLIO"));}
    BigDecimal read(){return service.feature(4,2,HardState.PASS);}
    @Test void oneIntersectionOverThreeUnionUsesExistingPrecision(){assertEquals(0,new BigDecimal("0.3333333333333333333333333333333333").compareTo(read()));}
    @Test void identicalSetsAreOneRegardlessOfOrder(){when(facts.personal(4)).thenReturn(List.of("AWARD","LEARNING"));assertEquals(0,BigDecimal.ONE.compareTo(read()));}
    @Test void disjointKnownGoalsAreZeroWithoutAFloor(){when(facts.personal(4)).thenReturn(List.of("PORTFOLIO","LONG_TERM"));assertEquals(0,BigDecimal.ZERO.compareTo(read()));}
    @Test void unknownOrFailedProjectDoesNotReadAnyFacts(){for(var project:List.of(HardState.UNKNOWN,HardState.FAIL))assertNull(service.feature(4,2,project));verifyNoInteractions(facts);}
    @Test void absentTeamGoalsDoNotReadPermissionOrPrivateGoals(){when(facts.submitted(2)).thenReturn(null);assertNull(read());when(facts.submitted(2)).thenReturn(List.of());assertNull(read());verify(facts,never()).permitted(anyLong());verify(facts,never()).personal(anyLong());}
    @Test void absentGrantDoesNotReadPersonalGoals(){when(facts.permitted(4)).thenReturn(false);assertNull(read());verify(facts,never()).personal(anyLong());}
    @Test void revocationStopsTheNextRead(){assertNotNull(read());when(facts.permitted(4)).thenReturn(false);clearInvocations(facts);assertNull(read());verify(facts,never()).personal(anyLong());}
    @Test void missingPersonalGoalsAreNotZero(){when(facts.personal(4)).thenReturn(null);assertNull(read());when(facts.personal(4)).thenReturn(List.of());assertNull(read());}
    @Test void duplicateTeamGoalsAreNotSilentlyCollapsed(){when(facts.submitted(2)).thenReturn(List.of("LEARNING","LEARNING"));assertNull(read());verify(facts,never()).permitted(anyLong());verify(facts,never()).personal(anyLong());}
    @Test void duplicatePersonalGoalsAreMissing(){when(facts.personal(4)).thenReturn(List.of("LEARNING","LEARNING"));assertNull(read());}
    @Test void unsupportedOrNullTeamGoalsNeverReadPrivate(){for(var list:List.of(List.of("WINNER"),Arrays.asList("LEARNING",null))){when(facts.submitted(2)).thenReturn(list);assertNull(read());}verify(facts,never()).personal(anyLong());}
    @Test void unsupportedOrNullPersonalGoalsNeverBecomeAScore(){for(var list:List.of(List.of("WINNER"),Arrays.asList("LEARNING",null))){when(facts.personal(4)).thenReturn(list);assertNull(read());}}
}
