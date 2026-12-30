package com.competitionpartner;

import com.competitionpartner.modules.matching.service.SportLevelMatchingService;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.Level;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.team.dto.PositionSportLevelDtos.Mode;
import com.competitionpartner.modules.team.dto.TeamSportDtos.Sport;
import com.competitionpartner.modules.user.mapper.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SportLevelFeatureTest {
    final PositionSportLevelMapper rules=mock(PositionSportLevelMapper.class);
    final TeamSportMapper teams=mock(TeamSportMapper.class);
    final SportCatalogMapper sports=mock(SportCatalogMapper.class);
    final SportLevelScaleMapper scales=mock(SportLevelScaleMapper.class);
    final SportLevelConsentMapper consents=mock(SportLevelConsentMapper.class);
    final PersonalSportLevelMapper profiles=mock(PersonalSportLevelMapper.class);
    final SportLevelMatchingService service=new SportLevelMatchingService(rules,teams,sports,scales,consents,profiles);
    final SportLevelScaleMapper.Row scale=new SportLevelScaleMapper.Row();
    @BeforeEach void setup(){
        when(teams.submitted(2)).thenReturn(new Sport("1","SYNTH","合成",true));
        var sport=new SportCatalogMapper.Row();sport.id=1L;sport.enabled=true;when(sports.find(1)).thenReturn(sport);
        scale.id=7L;scale.sportId=1;scale.levelCount=20;scale.enabled=true;when(scales.find(1,7)).thenReturn(scale);
        when(scales.levels(7)).thenReturn(IntStream.range(0,20).mapToObj(i->new Level(i,"L_"+i,"合成"+i)).toList());
        rule(true,3,8,5);when(consents.permitted(4)).thenReturn(1);level(7,5);
    }
    void rule(boolean hard,int min,int max,Integer target){when(rules.submitted(2,3)).thenReturn(new PositionSportLevelMapper.Row(1,Mode.RANGE,hard,7L,min,max,target));}
    void level(long id,int index){when(profiles.find(4,1)).thenReturn(new PersonalSportLevelMapper.Row(1,com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.Mode.SELECTED,id,index));}
    BigDecimal read(){return service.feature(4,2,3,HardState.PASS);}
    void same(String value){assertEquals(0,new BigDecimal(value).compareTo(read()));}
    @Test void exactTargetIsOne(){same("1");}
    @Test void fullScaleWidthIsNineteenNotAllowedIntervalWidthFive(){
        level(7,3);same("0.8947368421052631578947368421052632");
        level(7,8);same("0.8421052631578947368421052631578947");
    }
    @Test void twoLevelScaleCanProduceKnownZeroWithoutAFloor(){
        scale.levelCount=2;when(scales.levels(7)).thenReturn(List.of(new Level(0,"A","合成"),new Level(1,"B","合成")));
        rule(true,0,1,1);level(7,0);same("0");
    }
    @Test void pointIntervalUsesFullScaleWidthAndDoesNotDivideByZero(){rule(true,5,5,5);same("1");}
    @Test void missingTargetDoesNotReadPrivateButStillAllowsHardRangeCheck(){
        rule(true,3,8,null);assertNull(read());verifyNoInteractions(consents,profiles);
        assertEquals(HardState.PASS,service.check(4,2,3,HardState.PASS).state());
    }
    @Test void unknownOrFailedProjectReadsNothingElse(){
        for(var project:List.of(HardState.UNKNOWN,HardState.FAIL))assertNull(service.feature(4,2,3,project));
        verifyNoInteractions(rules,teams,sports,scales,consents,profiles);
    }
    @Test void independentGrantPrecedesEveryPrivateLevelRead(){when(consents.permitted(4)).thenReturn(0);assertNull(read());verifyNoInteractions(profiles);}
    @Test void absentAndUnknownNeverReadPrivate(){
        when(rules.submitted(2,3)).thenReturn(null);assertNull(read());
        when(rules.submitted(2,3)).thenReturn(new PositionSportLevelMapper.Row(1,Mode.UNKNOWN,false,null,null,null,null));assertNull(read());
        verifyNoInteractions(consents,profiles,scales);
    }
    void unrestricted(){when(rules.submitted(2,3)).thenReturn(new PositionSportLevelMapper.Row(1,Mode.ANY,false,null,null,null,null));}
    @Test void explicitAnyIsOneWithoutReadingScaleConsentOrPrivateLevel(){
        unrestricted();same("1");assertEquals(HardState.PASS,service.check(4,2,3,HardState.PASS).state());
        verifyNoInteractions(scales,consents,profiles);
    }
    @Test void explicitAnyStillRequiresPassedProjectForFeature(){
        unrestricted();for(var project:List.of(HardState.UNKNOWN,HardState.FAIL))assertNull(service.feature(4,2,3,project));
        verifyNoInteractions(rules,teams,sports,scales,consents,profiles);
    }
    @Test void explicitAnyWithDisabledSportIsMissingWithoutScaleOrPrivateReads(){
        unrestricted();sports.find(1).enabled=false;assertNull(read());verifyNoInteractions(scales,consents,profiles);
    }
    @Test void explicitAnyWithMissingOrMismatchedParentIsMissing(){
        unrestricted();when(teams.submitted(2)).thenReturn(null);assertNull(read());
        when(teams.submitted(2)).thenReturn(new Sport("2","OTHER","合成",true));assertNull(read());
        verifyNoInteractions(sports,scales,consents,profiles);
    }
    @Test void invalidAnyHardFlagCannotBecomeOneOrHardPass(){
        when(rules.submitted(2,3)).thenReturn(new PositionSportLevelMapper.Row(1,Mode.ANY,true,null,null,null,null));
        assertNull(read());assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());verifyNoInteractions(scales,consents,profiles);
    }
    @Test void anyWithUnexpectedRangeFieldsIsMissingRatherThanInferredAsUnlimited(){
        for(var row:List.of(new PositionSportLevelMapper.Row(1,Mode.ANY,false,7L,null,null,null),
                new PositionSportLevelMapper.Row(1,Mode.ANY,false,null,0,null,null),
                new PositionSportLevelMapper.Row(1,Mode.ANY,false,null,null,1,null),
                new PositionSportLevelMapper.Row(1,Mode.ANY,false,null,null,null,0))){
            when(rules.submitted(2,3)).thenReturn(row);assertNull(read());assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());
        }
        verifyNoInteractions(scales,consents,profiles);
    }
    @Test void anyConstantDoesNotAuthorizeASeparateRange(){
        unrestricted();same("1");rule(false,3,8,5);when(consents.permitted(4)).thenReturn(0);
        assertNull(read());verifyNoInteractions(profiles);
    }
    @Test void optionalRangeUsesFullScaleWidthIncludingBothBounds(){
        rule(false,3,8,5);same("1");level(7,3);same("0.8947368421052631578947368421052632");
        level(7,8);same("0.8421052631578947368421052631578947");
    }
    @Test void optionalRangeOutsideEitherBoundIsKnownZeroRatherThanExclusion(){
        rule(false,3,8,5);
        for(int index:new int[]{0,2,9,19}){level(7,index);same("0");assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());}
    }
    @Test void optionalHardPhaseDoesNotReadScaleConsentOrPrivateLevel(){
        rule(false,3,8,5);assertEquals(HardState.UNKNOWN,service.check(4,2,3,HardState.PASS).state());
        verifyNoInteractions(scales,consents,profiles);
    }
    @Test void optionalRangeWithNoTargetDoesNotReadScaleConsentOrPrivateLevel(){
        rule(false,3,8,null);assertNull(read());verifyNoInteractions(scales,consents,profiles);
    }
    @Test void optionalRangeStillRequiresIndependentConsent(){
        rule(false,3,8,5);when(consents.permitted(4)).thenReturn(0);assertNull(read());verifyNoInteractions(profiles);
    }
    @Test void optionalDifferentScaleIsMissingEvenWhenLevelWouldBeOutsideRange(){
        rule(false,3,8,5);level(8,19);assertNull(read());
    }
    @Test void optionalDisabledOrIncompleteScaleIsMissingBeforePrivateRead(){
        rule(false,3,8,5);scale.enabled=false;assertNull(read());scale.enabled=true;
        when(scales.levels(7)).thenReturn(List.of(new Level(0,"A","合成"),new Level(2,"B","合成")));assertNull(read());
        verifyNoInteractions(consents,profiles);
    }
    @Test void optionalPointIntervalIsOneOnlyAtThePointAndZeroOutside(){
        rule(false,5,5,5);same("1");level(7,4);same("0");level(7,6);same("0");
    }
    @Test void outsideMandatoryRangeIsFilteredAndNeverBecomesAPartialFeature(){
        for(int index:new int[]{0,2,9,19}){level(7,index);assertNull(read());assertEquals(HardState.FAIL,service.check(4,2,3,HardState.PASS).state());}
    }
    @Test void differentScaleIsMissingWithoutConversion(){level(8,5);assertNull(read());}
    @Test void disabledOrIncompleteScalePrecedesPrivateReads(){
        scale.enabled=false;assertNull(read());scale.enabled=true;
        when(scales.levels(7)).thenReturn(IntStream.range(0,19).mapToObj(i->new Level(i,"L_"+i,"合成")).toList());assertNull(read());verifyNoInteractions(consents,profiles);
    }
    @Test void missingOrUnknownPersonalLevelIsNotZero(){
        when(profiles.find(4,1)).thenReturn(null);assertNull(read());
        when(profiles.find(4,1)).thenReturn(new PersonalSportLevelMapper.Row(1,com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.Mode.UNKNOWN,null,null));assertNull(read());
    }
    @Test void nonContiguousScaleCannotDefineAWidth(){
        scale.levelCount=2;rule(true,0,1,1);
        when(scales.levels(7)).thenReturn(List.of(new Level(0,"A","合成"),new Level(2,"B","合成")));assertNull(read());verifyNoInteractions(consents,profiles);
    }
    @Test void invalidFrozenTargetOrWrongParentNeverReadsPrivate(){
        rule(true,3,8,9);assertNull(read());rule(true,3,8,5);
        when(teams.submitted(2)).thenReturn(new Sport("9","OTHER","合成",true));assertNull(read());verifyNoInteractions(consents,profiles);
    }
}
