package com.competitionpartner;

import com.competitionpartner.modules.team.dto.PositionSportDtos.*;
import com.competitionpartner.modules.team.service.PositionSportValidation;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PositionSportValidationTest {
    @Test void keepsUnknownAndAnyDistinctAndRequiresExplicitBoolean(){
        assertEquals(Mode.UNKNOWN,PositionSportValidation.normalize(new Update(1L,Mode.UNKNOWN,false,List.of())).mode());
        assertEquals(Mode.ANY,PositionSportValidation.normalize(new Update(1L,Mode.ANY,false,List.of())).mode());
        assertThrows(RuntimeException.class,()->PositionSportValidation.normalize(new Update(1L,Mode.ANY,null,List.of())));
    }
    @Test void normalizesNumericIdsWithoutChangingHardFlag(){
        var actual=PositionSportValidation.normalize(new Update(3L,Mode.SELECTED,true,List.of("10","2")));
        assertEquals(List.of("2","10"),actual.sportPositionIds());assertTrue(actual.hardRequired());
    }
    @Test void rejectsInvalidModesBoundsAndDuplicates(){
        for(var v:List.of(new Update(0L,Mode.UNKNOWN,false,List.of()),new Update(1L,Mode.UNKNOWN,true,List.of()),
            new Update(1L,Mode.ANY,false,List.of("1")),new Update(1L,Mode.SELECTED,false,List.of()),
            new Update(1L,Mode.SELECTED,false,List.of("1","1")),new Update(1L,Mode.SELECTED,false,List.of("1","2","3","4","5","6"))))
            assertThrows(RuntimeException.class,()->PositionSportValidation.normalize(v));
    }
    @Test void rejectsLossyOrNoncanonicalIds(){
        for(String id:List.of("01","0","-1","9223372036854775808","1.0","1e3"))
            assertThrows(RuntimeException.class,()->PositionSportValidation.normalize(new Update(1L,Mode.SELECTED,false,List.of(id))));
    }
}
