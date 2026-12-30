package com.competitionpartner;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewDisclosureClosedApiIT extends CooperationWindowApiTestSupport {
    @AfterEach void cleanupReviews(){for(var s:sources){db.update("DELETE FROM review_score_sharing_commands WHERE team_id=?",s.team());db.update("DELETE FROM review_score_sharing WHERE team_id=?",s.team());db.update("DELETE FROM review_scores WHERE team_id=?",s.team());db.update("DELETE FROM collaboration_reviews WHERE team_id=?",s.team());}for(long u:users)db.update("DELETE FROM business_idempotency WHERE actor_user_id=? AND operation='PRIVATE_REVIEW_SUBMIT'",u);}
    @Test void existingDisplayStillWorksWithoutStartingOrExposingTheClock()throws Exception{
        var f=fixture();String root="/me/teams/"+f.source().team(),a=root+"/reviews/"+f.b().user,b=root+"/reviews/"+f.a().user,received=root+"/received-reviews/"+f.a().user;
        data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);var score=Map.of("policyVersion","P10_V1","confirmed",true,"scores",Map.of("completion",3,"communication",3,"punctuality",3,"collaboration",3,"responsibility",3));
        data(f.a().send("POST",a,score,key(),true),200);data(f.b().send("POST",b,score,key(),true),200);data(f.a().send("POST",a+"/score-sharing",Map.of("policyVersion","RECIPIENT_SCORES_V1","expectedVersion",0,"allowScores",true,"confirmed",true),key(),true),200);
        data(f.b().send("GET",received,null,null,false),200);assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_score_disclosures",Integer.class));assertEquals(404,f.b().send("GET",received+"/appeal-window",null,null,false).statusCode());
    }
}
