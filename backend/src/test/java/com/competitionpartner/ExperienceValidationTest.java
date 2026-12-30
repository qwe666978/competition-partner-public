package com.competitionpartner;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.Create;
import com.competitionpartner.modules.resume.service.ExperienceService;
import com.competitionpartner.common.ApiException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ExperienceValidationTest {
    @Test void normalizesTextWithoutClaimingVerification(){var c=ExperienceService.normalize(new Create(" 自述 ","SPORTS","","",null,null));assertEquals("自述",c.title());assertEquals("",c.resultText());}
    @Test void datesAreOptionalButOrderedAndMysqlRepresentable(){
        for(var c:new Create[]{new Create("x","ARTS","","",LocalDate.of(2026,2,2),LocalDate.of(2026,2,1)),new Create("x","ARTS","","",LocalDate.of(999,1,1),null)})assertThrows(ApiException.class,()->ExperienceService.normalize(c));
    }
    @Test void missingDomainBlankTitleAndLongOrControlTextReject(){
        for(var c:new Create[]{new Create(" ","ARTS","","",null,null),new Create("x","sports","","",null,null),new Create("x","ARTS",null,"",null,null),new Create("x","ARTS","","x".repeat(2001),null,null),new Create("x\u0000","ARTS","","",null,null)})assertThrows(ApiException.class,()->ExperienceService.normalize(c));
    }
}
