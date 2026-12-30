package com.competitionpartner;

import com.competitionpartner.modules.review.mapper.ReviewDisclosureMapper;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true",
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewDisclosureApiIT extends CooperationWindowApiTestSupport {
    @MockitoSpyBean ReviewDisclosureMapper disclosures;
    @MockitoSpyBean Clock time;
    @AfterEach void cleanupDisclosures(){
        reset(disclosures,time);
        for(var s:sources){
            db.update("DELETE FROM review_score_disclosures WHERE team_id=?",s.team());
            db.update("DELETE FROM review_score_sharing_commands WHERE team_id=?",s.team());
            db.update("DELETE FROM review_score_sharing WHERE team_id=?",s.team());
            db.update("DELETE FROM review_scores WHERE team_id=?",s.team());
            db.update("DELETE FROM collaboration_reviews WHERE team_id=?",s.team());
        }
        for(long u:users)db.update("DELETE FROM business_idempotency WHERE actor_user_id=? AND operation='PRIVATE_REVIEW_SUBMIT'",u);
    }
    private String review(Fixture f,long target){return "/me/teams/"+f.source().team()+"/reviews/"+target;}
    private String grant(Fixture f){return review(f,f.b().user)+"/score-sharing";}
    private String received(Fixture f,long author){return "/me/teams/"+f.source().team()+"/received-reviews/"+author;}
    private String received(Fixture f){return received(f,f.a().user);}
    private String window(Fixture f){return received(f)+"/appeal-window";}
    private Map<String,Object> scores(){return Map.of("policyVersion","P10_V1","confirmed",true,"scores",Map.of("completion",1,"communication",2,"punctuality",3,"collaboration",4,"responsibility",5),"explanation","合成私有说明不得复制到展示记录");}
    private Map<String,Object> consent(long version,boolean allowed){return Map.of("policyVersion","RECIPIENT_SCORES_V1","expectedVersion",version,"allowScores",allowed,"confirmed",true);}
    private Fixture prepared()throws Exception{var f=fixture();data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);data(f.a().send("POST",review(f,f.b().user),scores(),key(),true),200);return f;}
    private void ready(Fixture f)throws Exception{data(f.a().send("POST",grant(f),consent(0,true),key(),true),200);data(f.b().send("POST",review(f,f.a().user),scores(),key(),true),200);}
    private int rows(Fixture f){return db.queryForObject("SELECT COUNT(*) FROM review_score_disclosures WHERE team_id=?",Integer.class,f.source().team());}
    private Instant first(Fixture f){return db.queryForObject("SELECT first_displayed_at FROM review_score_disclosures WHERE team_id=? AND reviewer_id=? AND reviewee_id=?",java.sql.Timestamp.class,f.source().team(),f.a().user,f.b().user).toInstant();}
    @Test void windowReadDoesNotCreateOrBackfillAnyDisplay()throws Exception{
        var f=prepared();var view=data(f.b().send("GET",window(f),null,null,false),200);
        assertEquals("NOT_RECORDED",view.get("state").asText());assertTrue(view.get("firstDisplayedAt").isNull());assertTrue(view.get("closesAt").isNull());assertFalse(view.get("submissionAvailable").asBoolean());
        assertEquals(0,rows(f));ready(f);data(f.b().send("GET",window(f),null,null,false),200);assertEquals(0,rows(f));
    }
    @Test void successfulScoreBodyCreatesOneMinimalDirectionalRecord()throws Exception{
        var f=prepared();ready(f);var result=data(f.b().send("GET",received(f),null,null,false),200);
        assertEquals(Set.of("scores","notice"),result.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals(1,rows(f));var x=data(f.b().send("GET",window(f),null,null,false),200);
        assertEquals(Set.of("state","policyVersion","firstDisplayedAt","closesAt","submissionAvailable"),x.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals(first(f),Instant.parse(x.get("firstDisplayedAt").asText()));assertEquals(first(f).plus(Duration.ofDays(14)),Instant.parse(x.get("closesAt").asText()));assertEquals("PERIOD_OPEN",x.get("state").asText());assertFalse(x.get("submissionAvailable").asBoolean());
        assertEquals(List.of("team_id","reviewer_id","reviewee_id","policy_version","first_displayed_at"),db.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='review_score_disclosures' ORDER BY ordinal_position",String.class));
        var opposite=data(f.a().send("GET",received(f,f.b().user)+"/appeal-window",null,null,false),200);assertEquals("NOT_RECORDED",opposite.get("state").asText());
    }
    @Test void headChecksPermissionButNeverStartsTheClock()throws Exception{
        var f=prepared();ready(f);var h=f.b().send("HEAD",received(f),null,null,false);assertEquals(200,h.statusCode());assertEquals("",h.body());assertEquals(0,rows(f));
        assertEquals(200,f.b().send("HEAD",window(f),null,null,false).statusCode());assertEquals(0,rows(f));data(f.b().send("GET",received(f),null,null,false),200);assertEquals(1,rows(f));
    }
    @Test void hiddenOrUnavailableScoresDoNotFormARecord()throws Exception{
        var f=prepared();assertEquals(404,f.b().send("GET",received(f),null,null,false).statusCode());
        data(f.a().send("POST",grant(f),consent(0,true),key(),true),200);assertEquals(404,f.b().send("GET",received(f),null,null,false).statusCode());assertEquals(0,rows(f));
        data(f.b().send("POST",review(f,f.a().user),scores(),key(),true),200);db.update("DELETE FROM review_scores WHERE team_id=? AND reviewer_id=? AND dimension='COMPLETION'",f.source().team(),f.a().user);
        assertEquals(500,f.b().send("GET",received(f),null,null,false).statusCode());assertEquals(0,rows(f));
    }
    @Test void recordReadbackFailureRollsBackAndNoScoresEscape()throws Exception{
        var f=prepared();ready(f);doThrow(new IllegalStateException("synthetic disclosure failure")).when(disclosures).read(anyLong(),anyLong(),anyLong());
        var response=f.b().send("GET",received(f),null,null,false);assertEquals(500,response.statusCode());assertFalse(response.body().contains("\"scores\""));assertFalse(response.body().contains("合成私有说明"));assertEquals(0,rows(f));
        reset(disclosures);data(f.b().send("GET",received(f),null,null,false),200);assertEquals(1,rows(f));
    }
    @Test void repeatedAndConcurrentReadsKeepOneFirstTime()throws Exception{
        var f=prepared();ready(f);var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{gate.await();return f.b().send("GET",received(f),null,null,false);});var b=pool.submit(()->{gate.await();return f.b().send("GET",received(f),null,null,false);});gate.countDown();assertEquals(data(a.get(30,TimeUnit.SECONDS),200),data(b.get(30,TimeUnit.SECONDS),200));}finally{pool.shutdownNow();}
        assertEquals(1,rows(f));var first=first(f);data(f.b().send("GET",received(f),null,null,false),200);assertEquals(first,first(f));
    }
    @Test void revokeRegrantAndAuthorDisableDoNotEraseOrRestartWindow()throws Exception{
        var f=prepared();ready(f);data(f.b().send("GET",received(f),null,null,false),200);var x=data(f.b().send("GET",window(f),null,null,false),200);
        data(f.a().send("POST",grant(f),consent(1,false),key(),true),200);assertEquals(404,f.b().send("GET",received(f),null,null,false).statusCode());assertEquals(x,data(f.b().send("GET",window(f),null,null,false),200));
        data(f.a().send("POST",grant(f),consent(2,true),key(),true),200);data(f.b().send("GET",received(f),null,null,false),200);assertEquals(x,data(f.b().send("GET",window(f),null,null,false),200));
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.a().user);assertEquals(x,data(f.b().send("GET",window(f),null,null,false),200));assertEquals(404,f.b().send("GET",received(f),null,null,false).statusCode());
    }
    @Test void closedDatesAndExactBoundariesNeverOpenSubmission()throws Exception{
        var f=prepared();ready(f);data(f.b().send("GET",received(f),null,null,false),200);var start=first(f);
        for(var pair:List.of(Map.entry(start.minusNanos(1),"NOT_YET_OPEN"),Map.entry(start,"PERIOD_OPEN"),Map.entry(start.plus(Duration.ofDays(14)).minusNanos(1),"PERIOD_OPEN"),Map.entry(start.plus(Duration.ofDays(14)),"PERIOD_CLOSED"))){
            doReturn(pair.getKey()).when(time).instant();var x=data(f.b().send("GET",window(f),null,null,false),200);assertEquals(pair.getValue(),x.get("state").asText());assertFalse(x.get("submissionAvailable").asBoolean());
        }
    }
    @Test void guestAdminSelfBadIdsAndQueriesCannotReadOthersWindow()throws Exception{
        var f=prepared();ready(f);data(f.b().send("GET",received(f),null,null,false),200);var c=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",c.user);data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
        assertEquals(404,c.send("GET",window(f),null,null,false).statusCode());assertEquals(401,new Client().send("GET",window(f),null,null,false).statusCode());
        assertEquals(400,f.a().send("GET",window(f),null,null,false).statusCode());assertEquals(400,f.b().send("GET",window(f)+"?actorId="+f.a().user,null,null,false).statusCode());assertEquals(400,f.b().send("GET","/me/teams/0/received-reviews/"+f.a().user+"/appeal-window",null,null,false).statusCode());
        for(String method:List.of("POST","PUT","PATCH","DELETE"))assertEquals(405,f.b().send(method,window(f),Map.of(),key(),true).statusCode());
    }
    @Test void disabledRecipientCannotReadRecord()throws Exception{
        var f=prepared();ready(f);data(f.b().send("GET",received(f),null,null,false),200);db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.b().user);assertEquals(401,f.b().send("GET",window(f),null,null,false).statusCode());
    }
    @Test void fkAndPolicyCannotBeBypassedByStorageWrites()throws Exception{
        var f=prepared();ready(f);data(f.b().send("GET",received(f),null,null,false),200);
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE review_score_disclosures SET policy_version='OTHER' WHERE team_id=?",f.source().team()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("DELETE FROM collaboration_reviews WHERE team_id=?",f.source().team()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO review_score_disclosures VALUES(?,?,?,'REVIEW_APPEAL_WINDOW_V1',UTC_TIMESTAMP(6))",f.source().team(),f.a().user,f.a().user));
    }
    @Test void openApiWindowIsReadOnlyAndMinimal()throws Exception{
        var response=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());var doc=json.readTree(response.body());var p=doc.get("paths").get("/api/v1/me/teams/{team}/received-reviews/{author}/appeal-window");assertTrue(p.has("get"));assertFalse(p.has("post"));
        assertEquals(Set.of("state","policyVersion","firstDisplayedAt","closesAt","submissionAvailable"),doc.get("components").get("schemas").get("ReviewAppealWindowView").get("properties").properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
    }
}
