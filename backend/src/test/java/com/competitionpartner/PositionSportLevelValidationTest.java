package com.competitionpartner;
import com.competitionpartner.modules.team.dto.PositionSportLevelDtos.*;
import com.competitionpartner.modules.team.service.PositionSportLevelValidation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PositionSportLevelValidationTest {
    @Test void closedEndpointsAndOptionalTarget(){
        for(int min=0;min<20;min++)for(int max=min;max<20;max++){
            var b=new Update(1L,Mode.RANGE,true,"1",min,max,null);assertEquals(b,PositionSportLevelValidation.normalize(b));
            for(int target:new int[]{min,max})assertDoesNotThrow(()->PositionSportLevelValidation.normalize(new Update(1L,Mode.RANGE,false,"1",b.minimumIndex(),b.maximumIndex(),target)));
        }
    }
    @Test void invalidNullTypeIndependentCombinations(){
        assertThrows(RuntimeException.class,()->PositionSportLevelValidation.normalize(null));
        for(Mode m:Mode.values())if(m!=Mode.RANGE){
            assertDoesNotThrow(()->PositionSportLevelValidation.normalize(new Update(1L,m,false,null,null,null,null)));
            assertThrows(RuntimeException.class,()->PositionSportLevelValidation.normalize(new Update(1L,m,true,null,null,null,null)));
            assertThrows(RuntimeException.class,()->PositionSportLevelValidation.normalize(new Update(1L,m,false,"1",0,19,null)));
        }
    }
    @Test void invalidIdRangeAndTarget(){
        for(String id:new String[]{"0","01","-1","9223372036854775808",""})assertThrows(RuntimeException.class,()->PositionSportLevelValidation.normalize(new Update(1L,Mode.RANGE,false,id,0,19,null)));
        for(Integer[] bounds:new Integer[][]{{null,19,null},{0,null,null},{-1,19,null},{0,20,null},{3,2,null},{3,4,2},{3,4,5}})
            assertThrows(RuntimeException.class,()->PositionSportLevelValidation.normalize(new Update(1L,Mode.RANGE,false,"1",bounds[0],bounds[1],bounds[2])));
    }
}
