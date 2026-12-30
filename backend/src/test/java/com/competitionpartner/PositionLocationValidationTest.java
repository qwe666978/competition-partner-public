package com.competitionpartner;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.*;
import com.competitionpartner.modules.team.service.PositionLocationValidation;
import org.junit.jupiter.api.Test;
import java.util.*;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class PositionLocationValidationTest {
    @Test void canonicalizesNumericallyWithoutMutatingInput(){var input=new Update(2L,List.of(new PositionInput("Z",Mode.SELECTED_CITIES,List.of("10","2")),new PositionInput("A",Mode.ANY_CITY,List.of())));var canonical=PositionLocationValidation.normalize(input);assertEquals("A",canonical.positions().get(0).positionCode());assertEquals(List.of("2","10"),canonical.positions().get(1).cityIds());assertEquals(List.of("10","2"),input.positions().get(0).cityIds());}
    @Test void combinationsMustBeExplicitAndConsistent(){for(var mode:Mode.values())for(var ids:List.of(List.<String>of(),List.of("1"))){var input=new Update(1L,List.of(new PositionInput("DEV",mode,ids)));if((mode==Mode.SELECTED_CITIES)==!ids.isEmpty())assertDoesNotThrow(()->PositionLocationValidation.normalize(input));else assertThrows(RuntimeException.class,()->PositionLocationValidation.normalize(input));}}
    @Test void idsAndRoleSetsAreStrict(){for(String id:List.of("0","01","-1","1.0","9223372036854775808"))assertThrows(RuntimeException.class,()->PositionLocationValidation.normalize(new Update(1L,List.of(new PositionInput("DEV",Mode.SELECTED_CITIES,List.of(id))))));assertThrows(RuntimeException.class,()->PositionLocationValidation.normalize(new Update(1L,List.of(new PositionInput("DEV",Mode.SELECTED_CITIES,List.of("1","1"))))));}
    @Test void jsonDoesNotCoerceIdsModesOrVersions(){var j=new ObjectMapper();String input="{\"expectedVersion\":1,\"positions\":[{\"positionCode\":\"DEV\",\"mode\":\"SELECTED_CITIES\",\"cityIds\":[\"1\"]}]}";assertDoesNotThrow(()->j.readValue(input,Update.class));for(String bad:List.of(input.replace("[\"1\"]","[1]"),input.replace("\"SELECTED_CITIES\"","1"),input.replace(":1,",":\"1\",")))assertThrows(RuntimeException.class,()->j.readValue(bad,Update.class));}
}
