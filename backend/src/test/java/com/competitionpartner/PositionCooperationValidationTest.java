package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionCooperationDtos.*;
import com.competitionpartner.modules.team.service.PositionCooperationValidation;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PositionCooperationValidationTest {
    @Test void fiveModesRemainDistinctAndMissingHistoricalRuleIsUnknown(){
        assertEquals(Mode.UNKNOWN,PositionCooperationValidation.orUnknown(null));
        assertEquals(5,Mode.values().length);
        for(var mode:Mode.values())assertEquals(mode,PositionCooperationValidation.normalize(new Update(1L,List.of(new PositionInput("DEV",mode)))).positions().get(0).cooperationRequirement());
        assertNotEquals(Mode.BOTH_REQUIRED,Mode.EITHER);
    }
    @Test void canonicalOrderKeepsCaseSensitiveCodesAndBodyIdentity(){
        var a=new PositionInput("a",Mode.EITHER);var z=new PositionInput("Z",Mode.BOTH_REQUIRED);
        assertEquals(PositionCooperationValidation.normalize(new Update(1L,List.of(a,z))),PositionCooperationValidation.normalize(new Update(1L,List.of(z,a))));
        assertEquals("Z",PositionCooperationValidation.normalize(new Update(1L,List.of(a,z))).positions().get(0).positionCode());
    }
    @Test void invalidListsMissingModesCodesAndVersionsRejectWholeBody(){
        var valid=new PositionInput("DEV",Mode.UNKNOWN);
        assertThrows(ApiException.class,()->PositionCooperationValidation.normalize(null));
        for(var input:List.of(new Update(null,List.of(valid)),new Update(0L,List.of(valid)),new Update(1L,null),new Update(1L,List.of()),new Update(1L,Collections.nCopies(21,valid)),new Update(1L,List.of(valid,valid)),new Update(1L,Arrays.asList(valid,null)),new Update(1L,List.of(new PositionInput("坏编码",Mode.EITHER))),new Update(1L,List.of(new PositionInput("DEV",null)))))assertThrows(ApiException.class,()->PositionCooperationValidation.normalize(input));
    }
}
