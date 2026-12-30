package com.competitionpartner;
import com.competitionpartner.modules.user.dto.PersonalLocationDtos.*;
import com.competitionpartner.modules.user.service.PersonalLocationService;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PersonalLocationValidationTest {
 @Test void sortsNumericallyWithoutMutatingInput(){var input=new Update(0L,Mode.SELECTED_CITIES,List.of("10","2"),false,false);assertEquals(List.of("2","10"),PersonalLocationService.normalize(input).cityIds());assertEquals(List.of("10","2"),input.cityIds());}
 @Test void explicitStatesRequireConsistentCities(){for(var mode:Mode.values())for(var ids:List.of(List.<String>of(),List.of("1"))){var in=new Update(0L,mode,ids,false,false);if((mode==Mode.SELECTED_CITIES)==!ids.isEmpty())assertDoesNotThrow(()->PersonalLocationService.normalize(in));else assertThrows(RuntimeException.class,()->PersonalLocationService.normalize(in));}}
 @Test void privacyDependencyCannotBeBypassed(){assertThrows(RuntimeException.class,()->PersonalLocationService.normalize(new Update(0L,Mode.ANY_CITY,List.of(),false,true)));}
}
