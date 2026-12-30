package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionTimeDtos.*;
import com.competitionpartner.modules.team.service.PositionTimeValidation;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PositionTimeValidationTest {
    Rule rule(SyncMode mode,String hours,boolean hard){return new Rule(mode,hours==null?null:new BigDecimal(hours),hard);}
    @Test void explicitUnknownAndNoSyncRemainDistinctAndNeverInventHours(){
        assertEquals(new Rule(SyncMode.UNKNOWN,null,false),PositionTimeValidation.orUnknown(null));
        assertEquals(rule(SyncMode.NOT_REQUIRED,null,false),PositionTimeValidation.normalize(rule(SyncMode.NOT_REQUIRED,null,false)));
        assertEquals(rule(SyncMode.REQUIRED,null,false),PositionTimeValidation.normalize(rule(SyncMode.REQUIRED,null,false)));
    }
    @Test void acceptedQuarterHoursAreCanonicalIncludingEndpoints(){
        for(String value:List.of("0.25","0.50","1","2.5","168"))assertEquals(new BigDecimal(value).setScale(2),PositionTimeValidation.normalize(rule(SyncMode.REQUIRED,value,true)).weeklyHours());
    }
    @Test void rejectsZeroNegativesOverMaximumPrecisionAndNonQuarterHours(){
        for(String value:List.of("0","-1","168.25","0.1","1.01","2.000"))assertThrows(ApiException.class,()->PositionTimeValidation.normalize(rule(SyncMode.REQUIRED,value,false)),value);
    }
    @Test void hardMinimumRequiresHoursAndOtherModesForbidAnyHoursOrHardFlag(){
        assertThrows(ApiException.class,()->PositionTimeValidation.normalize(rule(SyncMode.REQUIRED,null,true)));
        for(var mode:List.of(SyncMode.UNKNOWN,SyncMode.NOT_REQUIRED)){
            assertThrows(ApiException.class,()->PositionTimeValidation.normalize(rule(mode,"1",false)));
            assertThrows(ApiException.class,()->PositionTimeValidation.normalize(rule(mode,null,true)));
        }
    }
    @Test void missingModeFlagOrRuleAreInvalid(){
        assertThrows(ApiException.class,()->PositionTimeValidation.normalize((Rule)null));
        assertThrows(ApiException.class,()->PositionTimeValidation.normalize(new Rule(null,null,false)));
        assertThrows(ApiException.class,()->PositionTimeValidation.normalize(new Rule(SyncMode.UNKNOWN,null,null)));
    }
    @Test void canonicalBodySortsCodesAndNormalizesDecimalIdentity(){
        var a=PositionTimeValidation.normalize(new Update(1L,List.of(new PositionInput("a",rule(SyncMode.REQUIRED,"2",false)),new PositionInput("Z",rule(SyncMode.UNKNOWN,null,false)))));
        var b=PositionTimeValidation.normalize(new Update(1L,List.of(new PositionInput("Z",rule(SyncMode.UNKNOWN,null,false)),new PositionInput("a",rule(SyncMode.REQUIRED,"2.00",false)))));
        assertEquals(a,b);assertEquals("Z",a.positions().get(0).positionCode());
    }
    @Test void invalidListsCodesDuplicateVersionAndNullElementsRejectWholeUpdate(){
        var valid=new PositionInput("DEV",rule(SyncMode.UNKNOWN,null,false));
        for(var input:List.of(new Update(0L,List.of(valid)),new Update(null,List.of(valid)),new Update(1L,List.of()),new Update(1L,null),new Update(1L,List.of(valid,valid)),new Update(1L,Collections.nCopies(21,valid)),new Update(1L,Arrays.asList(valid,null)),new Update(1L,List.of(new PositionInput("坏编码",valid.timeRequirement())))))assertThrows(ApiException.class,()->PositionTimeValidation.normalize(input));
    }
}
