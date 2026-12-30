package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=2","app.review-windows.writes-per-minute=1","app.test.rate-limit-context=review-disclosure"})
class ReviewDisclosureRateLimitApiIT extends CooperationWindowApiTestSupport {
    @Test void windowGetAndHeadShareTheExistingReadLimit()throws Exception{
        var f=fixture();long remaining=60-java.time.Instant.now().getEpochSecond()%60;if(remaining<3)Thread.sleep(remaining*1000+50);String p="/me/teams/"+f.source().team()+"/received-reviews/"+f.a().user+"/appeal-window";
        data(f.b().send("GET",p,null,null,false),200);assertEquals(200,f.b().send("HEAD",p,null,null,false).statusCode());var r=f.b().send("GET",url(f,f.a().user),null,null,false);assertEquals(429,r.statusCode());assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());
    }
}
