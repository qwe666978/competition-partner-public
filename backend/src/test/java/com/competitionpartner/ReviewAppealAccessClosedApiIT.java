package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.review-appeals.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewAppealAccessClosedApiIT extends ReviewAppealAccessTestSupport {
    @Test void fifthFlagIsClosedAndDoesNotExpandOldSubmissions()throws Exception{
        var c=submitted();var r=reviewer("MODERATOR");
        assertEquals(404,c.f().b().send("GET",own(c),null,null,false).statusCode());
        assertEquals(404,c.f().b().send("POST",own(c),grant(0,true),key(),true).statusCode());
        assertEquals(404,r.send("GET","/admin/review-appeal-tasks",null,null,false).statusCode());
        assertEquals(404,r.send("POST",task(c)+"/claim",claimBody(),key(),true).statusCode());
        assertEquals(404,r.send("GET",task(c),null,null,false).statusCode());
        data(c.f().b().send("GET",root(c),null,null,false),200);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_appeal_authorizations",Integer.class));
    }
}
