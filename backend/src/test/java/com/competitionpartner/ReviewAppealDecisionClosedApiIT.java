package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.review-appeals.enabled=true","app.review-appeal-access.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewAppealDecisionClosedApiIT extends ReviewAppealAccessTestSupport {
 @Test void sixthFlagIsClosed(){assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_appeal_decisions",Integer.class));}
 @Test void defaultFlagHidesNewResultsAndWrites()throws Exception{var c=submitted();var r=reviewer("ADMIN");assertEquals(404,c.f().b().send("GET",root(c)+"/decision",null,null,false).statusCode());assertEquals(404,r.send("POST",task(c)+"/decision",java.util.Map.of("policyVersion","REVIEW_APPEAL_DECISION_V1","outcome","KEEP_RULES","explanation","说明","confirmed",true),key(),true).statusCode());}
}
