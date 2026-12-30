package com.competitionpartner;

import com.competitionpartner.modules.resume.dto.ResumeSourceDtos.Save;
import com.competitionpartner.modules.resume.dto.PublicResumeDtos.Publish;
import com.competitionpartner.modules.resume.service.ResumeSourceService;
import com.competitionpartner.modules.resume.service.PublicResumeService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class ResumeSourceValidationTest {
    @Test void needsExplicitVersionPolicyAndConsent() {
        String key=UUID.randomUUID().toString();
        assertDoesNotThrow(()->ResumeSourceService.validate(new Save(0L,1L,true,"RESUME_SOURCE_V1",true),key));
        for(var value:new Save[]{new Save(0L,1L,true,"RESUME_SOURCE_V1",false),new Save(0L,1L,true,"PUBLIC_RESUME_V1",true),
            new Save(-1L,1L,false,"RESUME_SOURCE_V1",false),new Save(0L,0L,false,"RESUME_SOURCE_V1",false)})
            assertThrows(RuntimeException.class,()->ResumeSourceService.validate(value,key));
    }
    @Test void sourceVersionsAreOptionalOnlyForLegacyZeroAndCannotBeCoerced() {
        String key=UUID.randomUUID().toString();
        assertDoesNotThrow(()->PublicResumeService.validate(new Publish(0L,1L,1L,1L,"PUBLIC_RESUME_V1",true),key));
        assertThrows(RuntimeException.class,()->PublicResumeService.validate(new Publish(0L,1L,1L,1L,"PUBLIC_RESUME_V1",true,-1L),key));
        var json=new ObjectMapper();
        for(String body:new String[]{"{\"expectedVersion\":\"0\"}","{\"enabled\":1}","{\"consentAccepted\":\"true\"}"})
            assertThrows(RuntimeException.class,()->json.readValue(body,Save.class));
        assertThrows(RuntimeException.class,()->json.readValue("{\"expectedSourceSettingsVersion\":\"1\"}",Publish.class));
    }
}
