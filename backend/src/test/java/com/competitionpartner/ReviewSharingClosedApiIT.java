package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewSharingClosedApiIT extends CooperationWindowApiTestSupport {
    @Test void defaultFlagClosesSettingsAndReceivedEvenWhenPrivateSubmitEnabled()throws Exception{
        var f=fixture();String root="/me/teams/"+f.source().team();String p=root+"/reviews/"+f.b().user+"/score-sharing";
        assertEquals(404,f.a().send("GET",p,null,null,false).statusCode());assertEquals(404,f.a().send("POST",p,java.util.Map.of(),key(),true).statusCode());assertEquals(404,f.b().send("GET",root+"/received-reviews/"+f.a().user,null,null,false).statusCode());
    }
}
