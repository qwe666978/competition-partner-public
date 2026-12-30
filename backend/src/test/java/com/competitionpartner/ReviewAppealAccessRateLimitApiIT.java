package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.review-appeals.enabled=true","app.review-appeal-access.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=2","app.review-windows.writes-per-minute=1","app.test.rate-limit-context=appeal-access"})
class ReviewAppealAccessRateLimitApiIT extends CooperationWindowApiTestSupport {
    @Test void newOwnerAndReviewerPathsShareOriginalBudgets()throws Exception{
        var f=fixture();String p="/me/teams/"+f.source().team()+"/received-reviews/"+f.a().user+"/appeal/review-authorization";
        assertEquals(404,f.b().send("GET",p,null,null,false).statusCode());
        assertEquals(403,f.b().send("HEAD","/admin/review-appeal-tasks",null,null,false).statusCode());
        assertEquals(429,f.b().send("GET",p,null,null,false).statusCode());
        assertEquals(400,f.b().send("POST",p,java.util.Map.of(),key(),true).statusCode());
        var blocked=f.b().send("POST","/admin/review-appeal-tasks/00000000-0000-0000-0000-000000000000/claim",java.util.Map.of(),key(),true);
        assertEquals(429,blocked.statusCode());assertEquals("60",blocked.headers().firstValue("Retry-After").orElseThrow());
    }
}
