package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewAppealClosedApiIT extends CooperationWindowApiTestSupport {
    @Test void defaultFlagClosesAppealAndKeepsWindowCapabilityFalse()throws Exception{var f=fixture();String p="/me/teams/"+f.source().team()+"/received-reviews/"+f.a().user;assertEquals(404,f.b().send("GET",p+"/appeal",null,null,false).statusCode());assertEquals(404,f.b().send("POST",p+"/appeal",java.util.Map.of(),key(),true).statusCode());assertFalse(data(f.b().send("GET",p+"/appeal-window",null,null,false),200).get("submissionAvailable").asBoolean());}
}
