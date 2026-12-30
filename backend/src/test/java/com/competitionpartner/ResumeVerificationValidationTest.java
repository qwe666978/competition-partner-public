package com.competitionpartner;

import com.competitionpartner.modules.resume.dto.ResumeVerificationDtos.Save;
import com.competitionpartner.modules.resume.dto.PublicResumeDtos.Publish;
import com.competitionpartner.modules.resume.service.ResumeVerificationService;
import com.competitionpartner.modules.resume.service.PublicResumeService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class ResumeVerificationValidationTest {
    @Test void needsExplicitVersionPolicyAndConsent() {
        String key=UUID.randomUUID().toString();
        assertDoesNotThrow(()->ResumeVerificationService.validate(new Save(0L,1L,true,"RESUME_VERIFICATION_V1",true),key));
        for(var value:new Save[]{new Save(0L,1L,true,"RESUME_VERIFICATION_V1",false),new Save(0L,1L,true,"PUBLIC_RESUME_V1",true),
            new Save(-1L,1L,false,"RESUME_VERIFICATION_V1",false),new Save(0L,0L,false,"RESUME_VERIFICATION_V1",false)})
            assertThrows(RuntimeException.class,()->ResumeVerificationService.validate(value,key));
    }
    @Test void sourceVersionsAreOptionalOnlyForLegacyZeroAndCannotBeCoerced() {
        String key=UUID.randomUUID().toString();
        assertDoesNotThrow(()->PublicResumeService.validate(new Publish(0L,1L,1L,1L,"PUBLIC_RESUME_V1",true),key));
        assertThrows(RuntimeException.class,()->PublicResumeService.validate(new Publish(0L,1L,1L,1L,"PUBLIC_RESUME_V1",true,null,-1L),key));
        var json=new ObjectMapper();
        for(String body:new String[]{"{\"expectedVersion\":\"0\"}","{\"enabled\":1}","{\"consentAccepted\":\"true\"}"})
            assertThrows(RuntimeException.class,()->json.readValue(body,Save.class));
        assertThrows(RuntimeException.class,()->json.readValue("{\"expectedVerificationSettingsVersion\":\"1\"}",Publish.class));
    }
}
