package com.competitionpartner;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=2","app.review-windows.writes-per-minute=1"})
class CooperationWindowRateLimitApiIT extends CooperationWindowApiTestSupport {
    @Test void getAndHeadShareReadBudgetAndPostHasSeparateBudget() throws Exception {
        var f=fixture();var p=url(f,f.b().user);
        long remaining=60-java.time.Instant.now().getEpochSecond()%60;
        if(remaining<3)Thread.sleep(remaining*1000+50); // Keep the assertions inside one natural window.
        assertEquals(200,f.a().send("GET",p,null,null,false).statusCode());
        assertEquals(200,f.a().send("HEAD",p,null,null,false).statusCode());
        var blocked=f.a().send("GET",p,null,null,false);assertEquals(429,blocked.statusCode());assertEquals("60",blocked.headers().firstValue("Retry-After").orElseThrow());
        assertEquals(200,f.a().send("POST",p,body(),key(),true).statusCode());assertEquals(429,f.a().send("POST",p,body(),key(),true).statusCode());
    }
}
