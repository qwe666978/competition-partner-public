package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=2","app.review-windows.writes-per-minute=1","app.test.rate-limit-context=private-review"})
class PrivateReviewRateLimitApiIT extends CooperationWindowApiTestSupport {
    @Test void privateReadsAndWritesShareReviewLimits()throws Exception{
        var f=fixture();long remaining=60-java.time.Instant.now().getEpochSecond()%60;if(remaining<3)Thread.sleep(remaining*1000+50);
        String p="/me/teams/"+f.source().team()+"/reviews/"+f.b().user;
        assertEquals(404,f.a().send("GET",p,null,null,false).statusCode());assertEquals(200,f.a().send("HEAD",p+"/eligibility",null,null,false).statusCode());assertEquals(429,f.a().send("GET",url(f,f.b().user),null,null,false).statusCode());
        data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);var blocked=f.a().send("POST",p,java.util.Map.of(),key(),true);assertEquals(429,blocked.statusCode());assertEquals("60",blocked.headers().firstValue("Retry-After").orElseThrow());
    }
}
