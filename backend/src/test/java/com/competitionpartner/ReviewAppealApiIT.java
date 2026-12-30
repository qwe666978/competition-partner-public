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
    "app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.review-appeals.enabled=true",
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewAppealApiIT extends CooperationWindowApiTestSupport {
    @MockitoSpyBean ReviewDisclosureMapper disclosures;
    @MockitoSpyBean Clock time;
    @MockitoSpyBean com.competitionpartner.modules.review.mapper.ReviewAppealMapper appeals;
    @AfterEach void cleanupDisclosures(){
        reset(disclosures,time,appeals);
        for(var s:sources){
            db.update("DELETE FROM review_appeals WHERE team_id=?",s.team());
            db.update("DELETE FROM review_score_disclosures WHERE team_id=?",s.team());
            db.update("DELETE FROM review_score_sharing_commands WHERE team_id=?",s.team());
            db.update("DELETE FROM review_score_sharing WHERE team_id=?",s.team());
            db.update("DELETE FROM review_scores WHERE team_id=?",s.team());
            db.update("DELETE FROM collaboration_reviews WHERE team_id=?",s.team());
        }
        for(long u:users)db.update("DELETE FROM business_idempotency WHERE actor_user_id=? AND operation IN ('PRIVATE_REVIEW_SUBMIT','REVIEW_APPEAL_SUBMIT')",u);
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
    private Fixture eligible()throws Exception{var f=prepared();ready(f);data(f.b().send("GET",received(f),null,null,false),200);return f;}
    private String appeal(Fixture f){return received(f)+"/appeal";}
    private Map<String,Object> command(){return new LinkedHashMap<>(Map.of("policyVersion","REVIEW_APPEAL_SUBMIT_V1","confirmed",true,"reason","合成私有申诉理由<script>原文保存</script>"));}
    @Test void submitOwnReadAndCapabilityArePrivate()throws Exception{
        var f=eligible();assertTrue(data(f.b().send("GET",window(f),null,null,false),200).get("submissionAvailable").asBoolean());
        var r=data(f.b().send("POST",appeal(f),command(),key(),true),200);assertEquals("SUBMITTED",r.get("state").asText());assertFalse(r.has("reason"));
        var own=data(f.b().send("GET",appeal(f),null,null,false),200);assertEquals(command().get("reason"),own.get("reason").asText());assertEquals(r.get("id"),own.get("id"));
        assertEquals(Set.of("id","state","policyVersion","submittedAt","reason"),own.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertFalse(data(f.b().send("GET",window(f),null,null,false),200).get("submissionAvailable").asBoolean());
        assertEquals(400,f.a().send("GET",appeal(f),null,null,false).statusCode());
        assertEquals(404,f.a().send("GET",received(f,f.b().user)+"/appeal",null,null,false).statusCode());
    }
    @Test void noDisclosureOrExpiredRejectWithoutWrites()throws Exception{
        var f=prepared();assertEquals(409,f.b().send("POST",appeal(f),command(),key(),true).statusCode());
        ready(f);data(f.b().send("GET",received(f),null,null,false),200);doReturn(first(f).plus(Duration.ofDays(14))).when(time).instant();
        assertEquals(409,f.b().send("POST",appeal(f),command(),key(),true).statusCode());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_appeals",Integer.class));
    }
    @Test void preciseStartAndEndAndSuccessfulReplayAfterDeadline()throws Exception{
        var f=eligible();var start=first(f);doReturn(start.minusNanos(1)).when(time).instant();assertEquals(409,f.b().send("POST",appeal(f),command(),key(),true).statusCode());
        doReturn(start).when(time).instant();String k=key();var r=data(f.b().send("POST",appeal(f),command(),k,true),200);
        doReturn(start.plus(Duration.ofDays(14))).when(time).instant();assertEquals(r,data(f.b().send("POST",appeal(f),command(),k,true),200));
        assertEquals(409,f.b().send("POST",appeal(f),command(),key(),true).statusCode());var changed=command();changed.put("reason","其他理由");assertEquals(409,f.b().send("POST",appeal(f),changed,k,true).statusCode());
        reset(time);var g=eligible();doReturn(first(g).plus(Duration.ofDays(14)).minusNanos(1)).when(time).instant();data(g.b().send("POST",appeal(g),command(),key(),true),200);
    }
    @Test void revocationAuthorDisableAndBlockDoNotRemoveRightOrAlterDisplay()throws Exception{
        var f=eligible();data(f.a().send("POST",grant(f),consent(1,false),key(),true),200);db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.a().user);db.update("INSERT INTO user_blocks VALUES(?,?,UTC_TIMESTAMP(6))",f.a().user,f.b().user);
        data(f.b().send("POST",appeal(f),command(),key(),true),200);assertEquals(404,f.b().send("GET",received(f),null,null,false).statusCode());
        assertEquals(0,db.queryForObject("SELECT allow_scores FROM review_score_sharing WHERE team_id=?",Integer.class,f.source().team()));
    }
    @Test void strictBodyCsrfAndUnknownFieldsReject()throws Exception{
        var f=eligible();for(Object reason:List.of("", " \n\t", "字".repeat(2001),123)){var b=command();b.put("reason",reason);assertEquals(400,f.b().send("POST",appeal(f),b,key(),true).statusCode());}
        for(Object confirmed:List.of(false,"true",1)){var b=command();b.put("confirmed",confirmed);assertEquals(400,f.b().send("POST",appeal(f),b,key(),true).statusCode());}
        for(String field:List.of("policyVersion","reason","confirmed")){var b=command();b.remove(field);assertEquals(400,f.b().send("POST",appeal(f),b,key(),true).statusCode());}
        var b=command();b.put("actorId",f.a().user);assertEquals(400,f.b().send("POST",appeal(f),b,key(),true).statusCode());b=command();b.put("policyVersion","OTHER");assertEquals(400,f.b().send("POST",appeal(f),b,key(),true).statusCode());
        assertEquals(400,f.b().send("POST",appeal(f),command(),null,true).statusCode());assertEquals(403,f.b().send("POST",appeal(f),command(),key(),false).statusCode());assertEquals(400,f.b().send("GET",appeal(f)+"?actorId=1",null,null,false).statusCode());
        var unicode=command();unicode.put("reason","😀".repeat(2000));data(f.b().send("POST",appeal(f),unicode,key(),true),200);assertEquals(unicode.get("reason"),data(f.b().send("GET",appeal(f),null,null,false),200).get("reason").asText());
    }
    @Test void unrelatedAdminGuestDisabledAndEditingCannotBypass()throws Exception{
        var f=eligible();String k=key();data(f.b().send("POST",appeal(f),command(),k,true),200);var c=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",c.user);data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
        assertEquals(404,c.send("GET",appeal(f),null,null,false).statusCode());assertEquals(404,c.send("POST",appeal(f),command(),key(),true).statusCode());assertEquals(401,new Client().send("GET",appeal(f),null,null,false).statusCode());
        for(String method:List.of("PUT","PATCH","DELETE"))assertEquals(405,f.b().send(method,appeal(f),Map.of(),key(),true).statusCode());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.b().user);assertEquals(401,f.b().send("GET",appeal(f),null,null,false).statusCode());assertEquals(401,f.b().send("POST",appeal(f),command(),k,true).statusCode());
    }
    @Test void receiptFailureRollsBackAppealThenOriginalRequestWorks()throws Exception{
        var f=eligible();String k=key();doThrow(new IllegalStateException("synthetic appeal receipt failure")).when(appeals).remember(anyLong(),anyLong(),anyString(),anyString(),anyString());
        assertEquals(500,f.b().send("POST",appeal(f),command(),k,true).statusCode());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_appeals",Integer.class));reset(appeals);
        data(f.b().send("POST",appeal(f),command(),k,true),200);
    }
    @Test void concurrentSameAndDifferentKeysHaveOnlyOneAppeal()throws Exception{
        for(boolean same:List.of(true,false)){var f=eligible();String a=key(),b=same?a:key();var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
            try{var x=pool.submit(()->{gate.await();return f.b().send("POST",appeal(f),command(),a,true);});var y=pool.submit(()->{gate.await();return f.b().send("POST",appeal(f),command(),b,true);});gate.countDown();var r=x.get(30,TimeUnit.SECONDS);var s=y.get(30,TimeUnit.SECONDS);if(same)assertEquals(data(r,200),data(s,200));else assertEquals(List.of(200,409),java.util.stream.Stream.of(r.statusCode(),s.statusCode()).sorted().toList());}finally{pool.shutdownNow();}
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM review_appeals WHERE team_id=?",Integer.class,f.source().team()));
        }
    }
    @Test void submissionDoesNotFreezeGrantedScoresAndDatabaseGuardsHistory()throws Exception{
        var f=eligible();data(f.b().send("POST",appeal(f),command(),key(),true),200);data(f.b().send("GET",received(f),null,null,false),200);
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("DELETE FROM review_score_disclosures WHERE team_id=?",f.source().team()));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE review_appeals SET state='APPROVED' WHERE team_id=?",f.source().team()));
    }
    @Test void openApiHasPrivateSubmitAndOwnViewOnly()throws Exception{
        var r=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(200,r.statusCode());var d=json.readTree(r.body());var p=d.get("paths").get("/api/v1/me/teams/{team}/received-reviews/{author}/appeal");assertTrue(p.has("get"));assertTrue(p.has("post"));assertFalse(p.has("delete"));
        assertEquals(Set.of("id","state","policyVersion","submittedAt"),d.get("components").get("schemas").get("PrivateReviewAppealReceipt").get("properties").properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
    }
}
