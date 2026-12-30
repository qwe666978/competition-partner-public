package com.competitionpartner;
import com.competitionpartner.modules.team.dto.PositionExperienceDtos.*;
import com.competitionpartner.modules.team.service.PositionExperienceValidation;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PositionExperienceValidationTest {
 @Test void distinctModesAndBounds(){for(var mode:Mode.values())for(Integer count:Arrays.asList(null,0,1,20,21)){var input=new Update(1L,List.of(new PositionInput("DEV",new Rule(mode,count))));if(mode==Mode.EXPECTED?count!=null && count>=1 && count<=20:count==null)assertDoesNotThrow(()->PositionExperienceValidation.normalize(input));else assertThrows(RuntimeException.class,()->PositionExperienceValidation.normalize(input));}}
 @Test void sortAndDuplicateRoleRules(){var a=new PositionInput("A",new Rule(Mode.UNLIMITED,null));var z=new PositionInput("Z",new Rule(Mode.UNKNOWN,null));assertEquals(List.of(a,z),PositionExperienceValidation.normalize(new Update(1L,List.of(z,a))).positions());assertThrows(RuntimeException.class,()->PositionExperienceValidation.normalize(new Update(1L,List.of(a,a))));}
 @Test void missingRemainsUnknown(){assertEquals(new Rule(Mode.UNKNOWN,null),PositionExperienceValidation.orUnknown(null));}
}
