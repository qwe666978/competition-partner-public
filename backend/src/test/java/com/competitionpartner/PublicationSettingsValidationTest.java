package com.competitionpartner;
import com.competitionpartner.modules.resume.dto.PublicationSettingsDtos.*;
import com.competitionpartner.modules.resume.service.PublicationSettingsService;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class PublicationSettingsValidationTest {
 @Test void requiresExplicitPolicyConsentAndDistinctFields(){
  String key=UUID.randomUUID().toString();
  assertEquals(17,PublicationSettingsService.validate(new Save(0L,1L,true,List.of(Field.ROLE,Field.AWARDS),"RESUME_PUBLICATION_V1",true),key));
  for(var input:new Save[]{new Save(0L,1L,true,List.of(),"RESUME_PUBLICATION_V1",false),new Save(0L,1L,true,List.of(Field.ROLE,Field.ROLE),"RESUME_PUBLICATION_V1",true),new Save(-1L,1L,false,List.of(),"RESUME_PUBLICATION_V1",false),new Save(0L,0L,false,List.of(),"RESUME_PUBLICATION_V1",false),new Save(0L,1L,true,List.of(),"BAD",true)})assertThrows(RuntimeException.class,()->PublicationSettingsService.validate(input,key));
 }
 @Test void refusesCoercedFlagsVersionsAndNumericEnumOrdinals(){var json=new ObjectMapper();for(String raw:List.of("{\"enabled\":\"true\"}","{\"expectedVersion\":\"0\"}","{\"fields\":[0]}","{\"fields\":[\"FILES\"]}"))assertThrows(RuntimeException.class,()->json.readValue(raw,Save.class));}
}
