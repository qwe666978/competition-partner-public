package com.competitionpartner;
import com.competitionpartner.modules.resume.dto.AwardVerificationDtos.Save;
import com.competitionpartner.modules.resume.dto.PublicResumeDtos.Publish;
import com.competitionpartner.modules.resume.service.AwardVerificationService;
import com.competitionpartner.modules.resume.service.PublicResumeService;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class AwardVerificationValidationTest {
    final String a="11111111-1111-4111-8111-111111111111",b="22222222-2222-4222-8222-222222222222",key=UUID.randomUUID().toString();
    @Test void canonicalSetRequiresDistinctCurrentIdsAndExplicitConsent(){
        assertEquals(List.of(a,b),AwardVerificationService.validate(new Save(0L,1L,List.of(b,a),"AWARD_VERIFICATION_V1",true),key));
        for(var bad:List.of(new Save(0L,1L,List.of(a,a),"AWARD_VERIFICATION_V1",true),new Save(0L,1L,List.of(a),"AWARD_VERIFICATION_V1",false),new Save(0L,1L,List.of("other"),"AWARD_VERIFICATION_V1",true),new Save(-1L,1L,List.of(),"AWARD_VERIFICATION_V1",false),new Save(0L,1L,List.of(),"RESUME_VERIFICATION_V1",false))) assertThrows(RuntimeException.class,()->AwardVerificationService.validate(bad,key));
        assertDoesNotThrow(()->AwardVerificationService.validate(new Save(0L,1L,List.of(),"AWARD_VERIFICATION_V1",false),key));
    }
    @Test void malformedJsonAndPublicationReferenceCannotBypassVersionChecks(){
        var json=new ObjectMapper();for(String s:List.of("{\"expectedVersion\":\"0\"}","{\"consentAccepted\":1}"))assertThrows(RuntimeException.class,()->json.readValue(s,Save.class));
        assertThrows(RuntimeException.class,()->json.readValue("{\"expectedAwardVerificationSettingsVersion\":\"1\"}",Publish.class));
        assertDoesNotThrow(()->PublicResumeService.validate(new Publish(0L,1L,1L,1L,"PUBLIC_RESUME_V1",true),key));
        assertThrows(RuntimeException.class,()->PublicResumeService.validate(new Publish(0L,1L,1L,1L,"PUBLIC_RESUME_V1",true,null,null,-1L),key));
    }
}
