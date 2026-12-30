package com.competitionpartner;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.GamePlatformMapper;
import com.competitionpartner.modules.matching.service.*;
import com.competitionpartner.modules.team.dto.TeamGamePlatformDtos.Platform;
import com.competitionpartner.modules.team.mapper.TeamGamePlatformMapper;
import com.competitionpartner.modules.user.dto.PersonalGamePlatformDtos;
import com.competitionpartner.modules.user.mapper.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GamePlatformMatchingTest {
    final TeamGamePlatformMapper teams=mock(TeamGamePlatformMapper.class);
    final GamePlatformMapper platforms=mock(GamePlatformMapper.class);
    final GamePlatformConsentMapper consents=mock(GamePlatformConsentMapper.class);
    final PersonalGamePlatformMapper profiles=mock(PersonalGamePlatformMapper.class);
    final GamePlatformMatchingService service=new GamePlatformMatchingService(teams,platforms,consents,profiles);
    void required(boolean enabled){when(teams.submitted(8)).thenReturn(new Platform("12","4","P","private",true));var p=new GamePlatformMapper.Row();p.enabled=enabled;when(platforms.find(4,12)).thenReturn(p);}
    @Test void gameMustPassBeforeAnyPlatformRead(){for(var s:List.of(HardState.FAIL,HardState.UNKNOWN))assertEquals(HardState.UNKNOWN,service.check(5,8,s).state());verifyNoInteractions(teams,platforms,consents,profiles);}
    @Test void missingTeamPlatformDoesNotReadConsent(){assertEquals(HardState.UNKNOWN,service.check(5,8,HardState.PASS).state());verifyNoInteractions(platforms,consents,profiles);}
    @Test void unavailablePlatformDoesNotReadPrivateProfile(){required(false);assertEquals(HardState.UNKNOWN,service.check(5,8,HardState.PASS).state());verifyNoInteractions(consents,profiles);}
    @Test void noConsentNeverReadsPrivateProfile(){required(true);assertEquals(HardState.UNKNOWN,service.check(5,8,HardState.PASS).state());verifyNoInteractions(profiles);}
    @Test void explicitNoneDoesNotReadChoices(){required(true);when(consents.permitted(5)).thenReturn(1);when(profiles.find(5,4)).thenReturn(new PersonalGamePlatformMapper.Row(1,PersonalGamePlatformDtos.Mode.NONE));assertEquals(HardState.FAIL,service.check(5,8,HardState.PASS).state());verify(profiles,never()).choices(anyLong(),anyLong());}
    @Test void disabledReferenceCannotBeHiddenByMatchingChoice(){required(true);when(consents.permitted(5)).thenReturn(1);when(profiles.find(5,4)).thenReturn(new PersonalGamePlatformMapper.Row(1,PersonalGamePlatformDtos.Mode.SELECTED));when(profiles.choices(5,4)).thenReturn(List.of(new PersonalGamePlatformDtos.Platform("12","A","private",true),new PersonalGamePlatformDtos.Platform("13","B","private",false)));assertEquals(HardState.UNKNOWN,service.check(5,8,HardState.PASS).state());}
    @Test void wordingContainsNoPrivateChoices(){String message=PreviewExplanation.explain(Group.EXCLUDED,List.of(new HardCheck("ESPORT_PLATFORM",HardState.FAIL)));assertTrue(message.contains("电竞平台条件不满足"));assertTrue(message.contains("不是官方资格结论"));assertFalse(message.contains("ESPORT_PLATFORM"));assertFalse(message.contains("private"));}
}
