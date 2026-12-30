package com.competitionpartner;
import com.competitionpartner.modules.matching.service.SportLevelMatchingService;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.Level;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.team.dto.PositionSportLevelDtos.Mode;
import com.competitionpartner.modules.team.dto.TeamSportDtos.Sport;
import com.competitionpartner.modules.user.mapper.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SportLevelMatchingTest {
    PositionSportLevelMapper rules=mock(PositionSportLevelMapper.class);
    TeamSportMapper teams=mock(TeamSportMapper.class);
    SportCatalogMapper sports=mock(SportCatalogMapper.class);
    SportLevelScaleMapper scales=mock(SportLevelScaleMapper.class);
    SportLevelConsentMapper consents=mock(SportLevelConsentMapper.class);
    PersonalSportLevelMapper profiles=mock(PersonalSportLevelMapper.class);
    SportLevelMatchingService service=new SportLevelMatchingService(rules,teams,sports,scales,consents,profiles);
    @BeforeEach void setup(){
        when(teams.submitted(2)).thenReturn(new Sport("1","SYNTH","合成",true));
        var sport=new SportCatalogMapper.Row();sport.id=1L;sport.enabled=true;when(sports.find(1)).thenReturn(sport);
        var scale=new SportLevelScaleMapper.Row();scale.id=7L;scale.sportId=1;scale.levelCount=20;scale.enabled=true;when(scales.find(1,7)).thenReturn(scale);
        when(scales.levels(7)).thenReturn(IntStream.range(0,20).mapToObj(i->new Level(i,"L_"+i,"合成"+i)).toList());
    }
    void range(boolean hard){when(rules.submitted(2,3)).thenReturn(new PositionSportLevelMapper.Row(1,Mode.RANGE,hard,7L,3,8,5));}
    void ready(int index){when(consents.permitted(4)).thenReturn(1);when(profiles.find(4,1)).thenReturn(new PersonalSportLevelMapper.Row(1,com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.Mode.SELECTED,7L,index));}
    @Test void missingRuleNeverReadsPrivateState(){assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(consents,profiles);}
    @Test void anyNeedsNoPrivateGrantOrLevel(){when(rules.submitted(2,3)).thenReturn(new PositionSportLevelMapper.Row(1,Mode.ANY,false,null,null,null,null));assertEquals(HardState.PASS,service.check(4,2,3,HardState.UNKNOWN).state());verifyNoInteractions(consents,profiles,scales);}
    @Test void optionalRangeNeverReadsOrScoresPrivateLevel(){range(false);assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(consents,profiles,scales);}
    @Test void missingGrantPrecedesProfileRead(){range(true);assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(profiles);}
    @Test void projectUnknownOrFailedNeverReadsLevelConsent(){range(true);for(var p:new HardState[]{HardState.UNKNOWN,HardState.FAIL})assertEquals(HardState.UNKNOWN,service.check(4,2,3,p).state());verifyNoInteractions(consents,profiles);}
    @Test void closedIntervalUsesAllIndicesWithoutScoreFloor(){range(true);for(int i=0;i<20;i++){ready(i);assertEquals(i>=3 && i<=8?HardState.PASS:HardState.FAIL,service.check(4,2,3,HardState.PASS).state());}}
    @Test void differentScaleIsUnknownRatherThanConverted(){range(true);ready(5);when(profiles.find(4,1)).thenReturn(new PersonalSportLevelMapper.Row(1,com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.Mode.SELECTED,8L,5));assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());}
    @Test void disabledScalePreventsPrivateReads(){range(true);var s=new SportLevelScaleMapper.Row();s.enabled=false;when(scales.find(1,7)).thenReturn(s);assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(consents,profiles);}
    @Test void incompleteScalePreventsPrivateReads(){range(true);when(scales.levels(7)).thenReturn(IntStream.range(0,19).mapToObj(i->new Level(i,"L_"+i,"合成"+i)).toList());assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(consents,profiles);}
    @Test void missingAndExplicitUnknownProfileAreUnknown(){range(true);when(consents.permitted(4)).thenReturn(1);assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());when(profiles.find(4,1)).thenReturn(new PersonalSportLevelMapper.Row(1,com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.Mode.UNKNOWN,null,null));assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());}
    @Test void disabledOrMismatchedParentPreventsAnyPrivateRead(){range(true);when(sports.find(1)).thenReturn(null);assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());when(teams.submitted(2)).thenReturn(new Sport("9","OTHER","合成",true));assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(consents,profiles);}
    @Test void invalidFrozenRangeRemainsUnknown(){range(true);when(rules.submitted(2,3)).thenReturn(new PositionSportLevelMapper.Row(1,Mode.RANGE,true,7L,8,3,null));assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(consents,profiles);}
}
