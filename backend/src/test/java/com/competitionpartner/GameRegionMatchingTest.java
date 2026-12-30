package com.competitionpartner;
import com.competitionpartner.modules.matching.service.GameRegionMatchingService;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.team.mapper.TeamGameRegionMapper;
import com.competitionpartner.modules.team.dto.TeamGameRegionDtos.Region;
import com.competitionpartner.modules.user.mapper.*;
import com.competitionpartner.modules.user.dto.PersonalGameRegionDtos.Mode;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class GameRegionMatchingTest {
 final TeamGameRegionMapper teams=mock(TeamGameRegionMapper.class);
 final PersonalGameRegionMapper profiles=mock(PersonalGameRegionMapper.class);
 final GameRegionConsentMapper consent=mock(GameRegionConsentMapper.class);
 final GameRegionMatchingService service=new GameRegionMatchingService(teams,profiles,consent);
 void required(){when(teams.submitted(8)).thenReturn(new Region("13","12","S","private",true));when(profiles.matchingRequirementEnabled(12,13)).thenReturn(true);}
 @Test void bothParentsMustPassBeforeAnyRead(){for(var state:List.of(HardState.UNKNOWN,HardState.FAIL)){assertEquals(HardState.UNKNOWN,service.check(5,8,state,HardState.PASS).state());assertEquals(HardState.UNKNOWN,service.check(5,8,HardState.PASS,state).state());}verifyNoInteractions(teams,profiles,consent);}
 @Test void absentRequirementReadsNothingPrivate(){assertEquals(HardState.UNKNOWN,service.check(5,8,HardState.PASS,HardState.PASS).state());verifyNoInteractions(profiles,consent);}
 @Test void noConsentNeverReadsPrivateChoices(){required();assertEquals(HardState.UNKNOWN,service.check(5,8,HardState.PASS,HardState.PASS).state());verify(profiles,never()).find(anyLong(),anyLong());verify(profiles,never()).matchingChoices(anyLong(),anyLong());}
 @Test void disabledOtherChoiceCannotBeHiddenByIntersection(){required();when(consent.permitted(5)).thenReturn(1);when(profiles.find(5,12)).thenReturn(new PersonalGameRegionMapper.Row(1,Mode.SELECTED));when(profiles.matchingChoices(5,12)).thenReturn(List.of(new PersonalGameRegionMapper.MatchChoice(13,true),new PersonalGameRegionMapper.MatchChoice(14,false)));assertEquals(HardState.UNKNOWN,service.check(5,8,HardState.PASS,HardState.PASS).state());}
}
