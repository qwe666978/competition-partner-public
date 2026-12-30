package com.competitionpartner;
import com.competitionpartner.modules.matching.service.SportPositionMatchingService;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.team.dto.PositionSportDtos.*;
import com.competitionpartner.modules.team.dto.TeamSportDtos.Sport;
import com.competitionpartner.modules.user.mapper.*;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class SportPositionMatchingTest {
    PositionSportMapper rules=mock(PositionSportMapper.class);
    TeamSportMapper teams=mock(TeamSportMapper.class);
    SportCatalogMapper sports=mock(SportCatalogMapper.class);
    SportPositionConsentMapper consent=mock(SportPositionConsentMapper.class);
    PersonalSportPositionMapper profiles=mock(PersonalSportPositionMapper.class);
    SportPositionMatchingService service=new SportPositionMatchingService(rules,teams,sports,consent,profiles);
    @BeforeEach void setup(){
        when(teams.submitted(2)).thenReturn(new Sport("1","SYNTH","合成",true));
        var row=new SportCatalogMapper.Row();row.id=1L;row.enabled=true;when(sports.find(1)).thenReturn(row);
    }
    void selected(){when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.SELECTED,true));when(rules.submittedItems(2,3)).thenReturn(List.of(new SportPosition("8","ROLE","合成",true)));when(rules.item(1,8)).thenReturn(new SportPosition("8","ROLE","合成",true));}
    @Test void missingIsUnknownWithoutAnyPrivateRead(){assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(consent,profiles);}
    @Test void anyDoesNotReadConsentOrProfile(){when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.ANY,false));assertEquals(HardState.PASS,service.check(4,2,3,HardState.UNKNOWN).state());verifyNoInteractions(consent,profiles);}
    @Test void softPreferenceNeverReadsPrivatePositions(){when(rules.submittedRule(2,3)).thenReturn(new PositionSportMapper.RuleRow(1,Mode.SELECTED,false));assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(consent,profiles);}
    @Test void projectUnknownShortCircuitsConsentAndProfile(){selected();assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.UNKNOWN).state());verifyNoInteractions(consent,profiles);}
    @Test void ungrantedShortCircuitsProfile(){selected();assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(profiles);}
    @Test void disabledRequiredPositionShortCircuitsPrivateRead(){selected();when(rules.item(1,8)).thenReturn(new SportPosition("8","ROLE","合成",false));assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(consent,profiles);}
    @Test void onlyIndependentGrantAndProjectMatchPermitAny(){selected();when(consent.permitted(4)).thenReturn(1);when(profiles.find(4,1)).thenReturn(new PersonalSportPositionMapper.Row(1,com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.Mode.ANY));assertEquals(HardState.PASS,service.check(4,2,3,HardState.PASS).state());verify(profiles,never()).choices(anyLong(),anyLong());}
}
