package com.competitionpartner;
import com.competitionpartner.modules.review.dto.ReviewAppealAccessDtos.*;
import com.competitionpartner.modules.review.service.ReviewAppealAccessService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ReviewAppealAccessValidationTest {
    @Test void explicitPolicyConfirmationAndSafeVersionRequired(){
        assertDoesNotThrow(()->ReviewAppealAccessService.validate(new Save("REVIEW_APPEAL_ACCESS_V1",0L,true,true)));
        assertDoesNotThrow(()->ReviewAppealAccessService.validate(new Save("REVIEW_APPEAL_ACCESS_V1",9007199254740990L,false,true)));
        for(var x:java.util.List.of(new Save("other",0L,true,true),new Save("REVIEW_APPEAL_ACCESS_V1",-1L,true,true),new Save("REVIEW_APPEAL_ACCESS_V1",9007199254740991L,true,true),new Save("REVIEW_APPEAL_ACCESS_V1",0L,null,true),new Save("REVIEW_APPEAL_ACCESS_V1",0L,true,false)))assertThrows(RuntimeException.class,()->ReviewAppealAccessService.validate(x));
        assertThrows(RuntimeException.class,()->ReviewAppealAccessService.validate((Save)null));
    }
    @Test void claimMustConfirmCurrentPolicy(){
        assertDoesNotThrow(()->ReviewAppealAccessService.validate(new Claim("REVIEW_APPEAL_ACCESS_V1",true)));
        assertThrows(RuntimeException.class,()->ReviewAppealAccessService.validate(new Claim("other",true)));
        assertThrows(RuntimeException.class,()->ReviewAppealAccessService.validate(new Claim("REVIEW_APPEAL_ACCESS_V1",false)));
        assertThrows(RuntimeException.class,()->ReviewAppealAccessService.validate((Claim)null));
    }
}
