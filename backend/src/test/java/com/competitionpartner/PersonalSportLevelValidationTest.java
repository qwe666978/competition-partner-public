package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.*;
import com.competitionpartner.modules.user.service.PersonalSportLevelService;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PersonalSportLevelValidationTest {
    @Test void zeroIndexIsExplicitSelectionWhileUnknownHasNoScaleOrIndex() {
        assertEquals(9L, PersonalSportLevelService.validate(new Update(0L,Mode.SELECTED,"9",0,true)));
        assertEquals(9L, PersonalSportLevelService.validate(new Update(5L,Mode.SELECTED,"9",19,true)));
        assertNull(PersonalSportLevelService.validate(new Update(0L,Mode.UNKNOWN,null,null,true)));
    }
    @Test void incompleteUnconfirmedAndOutOfRangeSelectionsAreRejected() {
        for (var input:Arrays.asList(null,new Update(null,Mode.SELECTED,"9",0,true),
                new Update(-1L,Mode.SELECTED,"9",0,true),new Update(0L,null,null,null,true),
                new Update(0L,Mode.SELECTED,"9",null,true),new Update(0L,Mode.SELECTED,null,0,true),
                new Update(0L,Mode.SELECTED,"9",-1,true),new Update(0L,Mode.SELECTED,"9",20,true),
                new Update(0L,Mode.UNKNOWN,"9",null,true),new Update(0L,Mode.UNKNOWN,null,0,true),
                new Update(0L,Mode.SELECTED,"9",0,false),new Update(0L,Mode.UNKNOWN,null,null,null)))
            assertThrows(ApiException.class,()->PersonalSportLevelService.validate(input));
    }
    @Test void scaleIdentifiersAreExactPositiveBigintStrings() {
        for (String id:Arrays.asList(null,"0","01","-1","9.0"," 9","9223372036854775808","x"))
            assertThrows(ApiException.class,()->PersonalSportLevelService.validate(new Update(0L,Mode.SELECTED,id,0,true)));
    }
}
