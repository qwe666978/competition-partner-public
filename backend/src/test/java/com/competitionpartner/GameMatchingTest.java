package com.competitionpartner;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.GameCatalogMapper;
import com.competitionpartner.modules.matching.service.*;
import com.competitionpartner.modules.team.dto.TeamGameDtos.Game;
import com.competitionpartner.modules.team.mapper.TeamGameMapper;
import com.competitionpartner.modules.user.dto.PersonalGameDtos;
import com.competitionpartner.modules.user.mapper.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GameMatchingTest {
    final GameConsentMapper consents=mock(GameConsentMapper.class);
    final PersonalGameMapper profiles=mock(PersonalGameMapper.class);
    final TeamGameMapper teams=mock(TeamGameMapper.class);
    final GameCatalogMapper games=mock(GameCatalogMapper.class);
    final GameMatchingService service=new GameMatchingService(consents,profiles,teams,games);

    void required(boolean enabled) {
        when(teams.submitted(8)).thenReturn(new Game("12","SYNTH","合成游戏",true));
        var row=new GameCatalogMapper.Row();row.enabled=enabled;
        when(games.find(12)).thenReturn(row);
    }

    @Test void missingDeclarationDoesNotReadConsentOrPrivateIntent() {
        assertEquals(HardState.UNKNOWN,service.check(5,8).state());verifyNoInteractions(consents,profiles,games);
    }
    @Test void disabledGameCannotReadConsentOrPrivateIntent() {
        required(false);assertEquals(HardState.UNKNOWN,service.check(5,8).state());verifyNoInteractions(consents,profiles);
    }
    @Test void deniedUseDoesNotReadPrivateIntent() {
        required(true);assertEquals(HardState.UNKNOWN,service.check(5,8).state());verifyNoInteractions(profiles);
    }
    @Test void explicitNoneDoesNotLoadChoices() {
        required(true);when(consents.permitted(5)).thenReturn(1);
        when(profiles.find(5)).thenReturn(new PersonalGameMapper.Row(1,PersonalGameDtos.Mode.NONE));
        assertEquals(HardState.FAIL,service.check(5,8).state());verify(profiles,never()).choices(anyLong());
    }
    @Test void emptyOrDisabledReferencesAreUnknownEvenWithAnIntersection() {
        required(true);when(consents.permitted(5)).thenReturn(1);
        when(profiles.find(5)).thenReturn(new PersonalGameMapper.Row(1,PersonalGameDtos.Mode.SELECTED));
        when(profiles.choices(5)).thenReturn(List.of());assertEquals(HardState.UNKNOWN,service.check(5,8).state());
        when(profiles.choices(5)).thenReturn(List.of(new PersonalGameDtos.Game("12","A","a",true),new PersonalGameDtos.Game("13","B","b",false)));
        assertEquals(HardState.UNKNOWN,service.check(5,8).state());
    }
    @Test void unknownOtherConditionsPreventScoresAndPositiveReasons() {
        var result=new RuleMatchingEngine().evaluate(new Input(Domain.ESPORTS,true,
            List.of(new HardCheck("ESPORT_GAME",HardState.PASS),new HardCheck("ESPORT_RANK",HardState.UNKNOWN)),Map.of()));
        assertEquals(Group.NEEDS_CONFIRMATION,result.group());assertNull(result.rawScore());assertTrue(result.supportingReasons().isEmpty());
        var message=PreviewExplanation.explain(result.group(),result.hardChecks());
        assertTrue(message.contains("赛季、段位资料或授权待确认"));
        assertFalse(message.contains("区服、赛季"));
        assertFalse(message.contains("ESPORT_GAME"));assertFalse(message.contains("12"));
    }
    @Test void failureWordingDoesNotRevealPrivateChoicesOrClaimOfficialIneligibility() {
        String message=PreviewExplanation.explain(Group.EXCLUDED,List.of(new HardCheck("ESPORT_GAME",HardState.FAIL)));
        assertTrue(message.contains("电竞游戏条件不满足"));assertTrue(message.contains("不是官方资格结论"));
        assertFalse(message.contains("ESPORT_GAME"));assertFalse(message.contains("合成游戏"));
    }
}
