package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.review-appeals.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=2","app.review-windows.writes-per-minute=1","app.test.rate-limit-context=review-appeal"})
class ReviewAppealRateLimitApiIT extends CooperationWindowApiTestSupport {
    @Test void appealSharesExistingReadAndWriteLimit()throws Exception{var f=fixture();long remaining=60-java.time.Instant.now().getEpochSecond()%60;if(remaining<3)Thread.sleep(remaining*1000+50);String p="/me/teams/"+f.source().team()+"/received-reviews/"+f.a().user;assertEquals(404,f.b().send("GET",p+"/appeal",null,null,false).statusCode());assertEquals(404,f.b().send("HEAD",p+"/appeal",null,null,false).statusCode());assertEquals(429,f.b().send("GET",p+"/appeal-window",null,null,false).statusCode());assertEquals(400,f.b().send("POST",p+"/appeal",java.util.Map.of(),key(),true).statusCode());var blocked=f.b().send("POST",p+"/appeal",java.util.Map.of(),key(),true);assertEquals(429,blocked.statusCode());assertEquals("60",blocked.headers().firstValue("Retry-After").orElseThrow());}
}
