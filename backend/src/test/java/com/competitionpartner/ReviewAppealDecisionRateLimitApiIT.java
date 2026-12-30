package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.review-appeals.enabled=true","app.review-appeal-access.enabled=true","app.review-appeal-decisions.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=2","app.review-windows.writes-per-minute=1","app.test.rate-limit-context=appeal-decision"})
class ReviewAppealDecisionRateLimitApiIT extends CooperationWindowApiTestSupport {
 @Test void partyAndDecisionPathsShareReadWriteBudgets()throws Exception{var f=fixture();var p="/me/teams/"+f.source().team()+"/received-reviews/"+f.a().user+"/appeal/decision";assertEquals(404,f.b().send("GET",p,null,null,false).statusCode());assertEquals(404,f.b().send("HEAD",p,null,null,false).statusCode());assertEquals(429,f.b().send("GET",p,null,null,false).statusCode());assertEquals(403,f.b().send("POST","/admin/review-appeal-tasks/00000000-0000-0000-0000-000000000000/decision",java.util.Map.of(),key(),true).statusCode());var r=f.b().send("POST",p,java.util.Map.of(),key(),true);assertEquals(429,r.statusCode());assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());}
}
