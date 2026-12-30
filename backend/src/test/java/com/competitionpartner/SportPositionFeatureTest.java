package com.competitionpartner;

import com.competitionpartner.modules.matching.service.SportPositionMatchingService;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.team.dto.PositionSportDtos.*;
import com.competitionpartner.modules.team.dto.TeamSportDtos.Sport;
import com.competitionpartner.modules.user.mapper.*;
import com.competitionpartner.modules.user.mapper.PersonalSportPositionMapper.Selection;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SportPositionFeatureTest {
    final PositionSportMapper rules=mock(PositionSportMapper.class);
    final TeamSportMapper teams=mock(TeamSportMapper.class);
    final SportCatalogMapper sports=mock(SportCatalogMapper.class);
    final SportPositionConsentMapper consent=mock(SportPositionConsentMapper.class);
    final PersonalSportPositionMapper profiles=mock(PersonalSportPositionMapper.class);
    final SportPositionMatchingService service=new SportPositionMatchingService(rules,teams,sports,consent,profiles);
    @BeforeEach void setup(){
        when(teams.submitted(2)).thenReturn(new Sport("1","SYNTH","合成",true));
        var row=new SportCatalogMapper.Row();row.id=1L;row.enabled=true;when(sports.find(1)).thenReturn(row);
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.SELECTED,false));
        when(rules.submittedItems(2,3)).thenReturn(List.of(new SportPosition("8","ROLE","合成",true)));
        when(rules.item(1,8)).thenReturn(new SportPosition("8","ROLE","合成",true));
        when(consent.permitted(4)).thenReturn(1);
        when(profiles.find(4,1)).thenReturn(new PersonalSportPositionMapper.Row(1,com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.Mode.SELECTED));
        when(profiles.matchingChoices(4,1)).thenReturn(List.of(new Selection(8,true)));
    }
    BigDecimal read(){return service.compatibility(4,2,3,HardState.PASS);}
    @Test void intersectionIsOneWithoutReadingPrivateLabels(){
        assertEquals(BigDecimal.ONE,read());verify(profiles).matchingChoices(4,1);verify(profiles,never()).choices(anyLong(),anyLong());
    }
    @Test void knownSoftMismatchIsZeroNotMissingOrExclusion(){
        when(profiles.matchingChoices(4,1)).thenReturn(List.of(new Selection(9,true)));
        assertEquals(BigDecimal.ZERO,read());assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());
    }
    @Test void hardMismatchIsFilteredNotScoredAsZero(){
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.SELECTED,true));
        when(profiles.matchingChoices(4,1)).thenReturn(List.of(new Selection(9,true)));
        assertEquals(HardState.FAIL,service.check(4,2,3,HardState.PASS).state());assertNull(read());
    }
    @Test void explicitlyAcceptingAnyPersonalPositionIsOneWithoutEnumeratingChoices(){
        when(profiles.find(4,1)).thenReturn(new PersonalSportPositionMapper.Row(1,com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.Mode.ANY));
        assertEquals(BigDecimal.ONE,read());verify(profiles,never()).matchingChoices(anyLong(),anyLong());verify(profiles,never()).choices(anyLong(),anyLong());
    }
    @Test void unknownOrFailedProjectReadsNothingElse(){
        for(var state:List.of(HardState.UNKNOWN,HardState.FAIL))assertNull(service.compatibility(4,2,3,state));
        verifyNoInteractions(rules,teams,sports,consent,profiles);
    }
    @Test void revokedGrantPrecedesEveryPrivateRead(){
        when(consent.permitted(4)).thenReturn(0);assertNull(read());verifyNoInteractions(profiles);
    }
    @Test void missingOrUnfilledProfileIsNotZero(){
        when(profiles.find(4,1)).thenReturn(null);assertNull(read());
        when(profiles.find(4,1)).thenReturn(new PersonalSportPositionMapper.Row(1,com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.Mode.UNKNOWN));
        assertNull(read());verify(profiles,never()).matchingChoices(anyLong(),anyLong());
    }
    @Test void absentOrUnknownRequirementIsMissingWithoutPrivateReads(){
        when(rules.submittedRule(2,3)).thenReturn(null);assertNull(read());
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.UNKNOWN,false));assertNull(read());
        verifyNoInteractions(consent,profiles);
    }
    @Test void explicitlyUnrestrictedRequirementIsOneWithoutConsentOrPrivateData(){
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.ANY,false));
        assertEquals(BigDecimal.ONE,read());
        verifyNoInteractions(consent,profiles);verify(rules,never()).submittedItems(anyLong(),anyLong());
        verify(rules,never()).item(anyLong(),anyLong());
    }
    @Test void unrestrictedRequirementStillNeedsPassedProject(){
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.ANY,false));
        for(var state:List.of(HardState.UNKNOWN,HardState.FAIL))assertNull(service.compatibility(4,2,3,state));
        verifyNoInteractions(rules,teams,sports,consent,profiles);
    }
    @Test void unrestrictedRequirementDoesNotAcceptDisabledSport(){
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.ANY,false));
        sports.find(1).enabled=false;assertNull(read());verifyNoInteractions(consent,profiles);
    }
    @Test void unrestrictedRequirementDoesNotAcceptMissingOrMismatchedParent(){
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.ANY,false));
        when(teams.submitted(2)).thenReturn(null);assertNull(read());
        when(teams.submitted(2)).thenReturn(new Sport("2","OTHER","合成",true));assertNull(read());
        verifyNoInteractions(sports,consent,profiles);
    }
    @Test void invalidUnrestrictedHardFlagRemainsMissing(){
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.ANY,true));
        assertNull(read());assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());
        verifyNoInteractions(consent,profiles);
    }
    @Test void unrestrictedValueCannotAuthorizeLaterSelectedRequirement(){
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.ANY,false));
        assertEquals(BigDecimal.ONE,read());
        when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.SELECTED,false));
        when(consent.permitted(4)).thenReturn(0);assertNull(read());verifyNoInteractions(profiles);
    }
    @Test void stoppedRequiredPositionPrecedesConsentAndPrivateRead(){
        when(rules.item(1,8)).thenReturn(new SportPosition("8","ROLE","合成",false));assertNull(read());verifyNoInteractions(consent,profiles);
    }
    @Test void stoppedDuplicateEmptyOrInvalidPersonalChoicesAreMissing(){
        for(var choices:List.of(List.<Selection>of(),List.of(new Selection(8,true),new Selection(9,false)),
                List.of(new Selection(8,true),new Selection(8,true)),List.of(new Selection(0,true)))){
            when(profiles.matchingChoices(4,1)).thenReturn(choices);assertNull(read());
        }
    }
    @Test void mismatchedParentOrStoppedSportNeverReadsPrivate(){
        when(teams.submitted(2)).thenReturn(new Sport("2","OTHER","合成",true));assertNull(read());
        when(teams.submitted(2)).thenReturn(new Sport("1","SYNTH","合成",true));sports.find(1).enabled=false;
        assertNull(read());verifyNoInteractions(consent,profiles);
    }
    @Test void emptyOrDuplicateRequirementNeverReadsPrivate(){
        for(var choices:List.of(List.<SportPosition>of(),List.of(new SportPosition("8","R","合成",true),new SportPosition("8","R","合成",true)))){
            when(rules.submittedItems(2,3)).thenReturn(choices);assertNull(read());
        }
        verifyNoInteractions(consent,profiles);
    }
}
