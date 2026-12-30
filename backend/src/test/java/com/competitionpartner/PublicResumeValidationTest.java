package com.competitionpartner;

import com.competitionpartner.modules.resume.dto.PublicResumeDtos.*;
import com.competitionpartner.modules.resume.service.PublicResumeService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class PublicResumeValidationTest {
    @Test void publicNameIsExplicitAndEnableNeedsConsent() {
        String key=UUID.randomUUID().toString();
        assertEquals("合成公开名",PublicResumeService.validate(new SaveProfile(0L," 合成公开名 ",true,"PUBLIC_RESUME_V1",true),key));
        for(var input:new SaveProfile[]{
            new SaveProfile(0L,"",true,"PUBLIC_RESUME_V1",true),new SaveProfile(0L,"名字",true,"PUBLIC_RESUME_V1",false),
            new SaveProfile(0L,"行\n名",true,"PUBLIC_RESUME_V1",true),new SaveProfile(0L,"长".repeat(41),false,"PUBLIC_RESUME_V1",false),
            new SaveProfile(-1L,"名字",false,"PUBLIC_RESUME_V1",false),new SaveProfile(0L,"名字",false,"BAD",false)})
            assertThrows(RuntimeException.class,()->PublicResumeService.validate(input,key));
    }
    @Test void publicationRequiresAllFourVersionsAndSeparatePolicy() {
        String key=UUID.randomUUID().toString();
        PublicResumeService.validate(new Publish(0L,1L,9007199254740991L,1L,"PUBLIC_RESUME_V1",true),key);
        for(var input:new Publish[]{new Publish(0L,0L,1L,1L,"PUBLIC_RESUME_V1",true),new Publish(0L,1L,1L,null,"PUBLIC_RESUME_V1",true),
            new Publish(0L,1L,1L,1L,"RESUME_PUBLICATION_V1",true),new Publish(0L,1L,1L,1L,"PUBLIC_RESUME_V1",false)})
            assertThrows(RuntimeException.class,()->PublicResumeService.validate(input,key));
    }
    @Test void noCoercionOfVersionsNamesOrConfirmations() {
        var json=new ObjectMapper();
        for(String input:new String[]{"{\"expectedVersion\":\"0\"}","{\"publicName\":123}","{\"enabled\":\"true\"}","{\"consentAccepted\":1}"})
            assertThrows(RuntimeException.class,()->json.readValue(input,SaveProfile.class));
    }
}
