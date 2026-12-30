package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.PersonalCooperationDtos.*;
import com.competitionpartner.modules.user.service.PersonalCooperationService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class PersonalCooperationValidationTest {
    @Test void fourExplicitModesRemainDistinctAndDoNotInferOldHybrid(){
        assertEquals(4,Mode.values().length);
        for(var mode:Mode.values())assertDoesNotThrow(()->PersonalCooperationService.validate(new Update(0L,mode,false,false)));
        assertThrows(IllegalArgumentException.class,()->Mode.valueOf("HYBRID"));
    }
    @Test void completeFieldsAndNonnegativeVersionAreRequired(){
        assertThrows(ApiException.class,()->PersonalCooperationService.validate(null));
        for(var v:new Update[]{new Update(null,Mode.UNKNOWN,false,false),new Update(-1L,Mode.UNKNOWN,false,false),new Update(0L,null,false,false),new Update(0L,Mode.UNKNOWN,null,false),new Update(0L,Mode.UNKNOWN,false,null)})assertThrows(ApiException.class,()->PersonalCooperationService.validate(v));
    }
    @Test void displayRequiresUseAndNeverSilentlyRevokesEitherFlag(){
        assertThrows(ApiException.class,()->PersonalCooperationService.validate(new Update(1L,Mode.BOTH_ACCEPTED,false,true)));
        assertDoesNotThrow(()->PersonalCooperationService.validate(new Update(1L,Mode.BOTH_ACCEPTED,true,true)));
        assertDoesNotThrow(()->PersonalCooperationService.validate(new Update(1L,Mode.BOTH_ACCEPTED,true,false)));
    }
    @Test void strictJsonRejectsOrdinalModesCoercedFlagsAndNonintegerVersions(){
        var json=new ObjectMapper();
        String good="{\"expectedVersion\":0,\"mode\":\"UNKNOWN\",\"useForMatching\":false,\"displaySummary\":false}";
        assertDoesNotThrow(()->PersonalCooperationService.validate(json.readValue(good,Update.class)));
        for(String bad:new String[]{good.replace("\"UNKNOWN\"","1"),good.replace("\"UNKNOWN\"","\"HYBRID\""),good.replace("false","\"false\""),good.replace("false","0"),good.replace(":0",":0.0"),good.replace(":0",":\"0\""),good.replace(":0",":9223372036854775808")})assertThrows(RuntimeException.class,()->PersonalCooperationService.validate(json.readValue(bad,Update.class)),bad);
    }
}
