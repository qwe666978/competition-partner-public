package com.competitionpartner;
import com.competitionpartner.modules.review.dto.ReviewAppealDecisionDtos.Submit;
import com.competitionpartner.modules.review.service.ReviewAppealDecisionService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ReviewAppealDecisionValidationTest {
 @Test void policyOutcomeAndExplicitConfirmationRequired(){
  for(var v:java.util.List.of(new Submit("x","KEEP_RULES","说明",true),new Submit("REVIEW_APPEAL_DECISION_V1","RESTORE","说明",true),new Submit("REVIEW_APPEAL_DECISION_V1","KEEP_RULES","说明",false)))assertThrows(RuntimeException.class,()->ReviewAppealDecisionService.validate(v));
  assertThrows(RuntimeException.class,()->ReviewAppealDecisionService.validate(null));
 }
 @Test void unicodeAndBlankBoundaries(){
  assertDoesNotThrow(()->ReviewAppealDecisionService.validate(new Submit("REVIEW_APPEAL_DECISION_V1","HIDE_RECEIVED","😀".repeat(1000),true)));
  for(String text:java.util.List.of(""," \n\u3000","😀".repeat(1001),"\ud800","x\udc00"))assertThrows(RuntimeException.class,()->ReviewAppealDecisionService.validate(new Submit("REVIEW_APPEAL_DECISION_V1","KEEP_RULES",text,true)));
 }
}
