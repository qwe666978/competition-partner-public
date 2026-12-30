package com.competitionpartner;
import com.competitionpartner.modules.review.dto.ReviewAppealDtos.Submit;
import com.competitionpartner.modules.review.service.ReviewAppealService;
import com.competitionpartner.common.ApiException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ReviewAppealValidationTest {
    @Test void invalidUnicodeAndBlankAreRejected(){for(String s:new String[]{"", "\u3000", "\ud800", "\udc00", "字".repeat(2001)})assertThrows(ApiException.class,()->ReviewAppealService.validate(new Submit("REVIEW_APPEAL_SUBMIT_V1",true,s)));}
    @Test void codePointLimitAcceptsEmojiWithoutChangingText(){assertDoesNotThrow(()->ReviewAppealService.validate(new Submit("REVIEW_APPEAL_SUBMIT_V1",true,"😀".repeat(2000))));}
    @Test void policyAndConfirmationCannotBeSkipped(){assertThrows(ApiException.class,()->ReviewAppealService.validate(new Submit("OTHER",true,"理由")));assertThrows(ApiException.class,()->ReviewAppealService.validate(new Submit("REVIEW_APPEAL_SUBMIT_V1",false,"理由")));}
}
