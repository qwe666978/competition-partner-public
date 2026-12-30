package com.competitionpartner;

import com.competitionpartner.modules.review.mapper.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.private-reviews.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class PrivateReviewApiIT extends CooperationWindowApiTestSupport {
    @MockitoSpyBean ReviewStorageMapper reviews;
    @MockitoSpyBean PrivateReviewMapper privateReviews;
    @AfterEach void removeReviews(){reset(reviews,privateReviews);for(var s:sources){db.update("DELETE FROM review_scores WHERE team_id=?",s.team());db.update("DELETE FROM collaboration_reviews WHERE team_id=?",s.team());}for(long u:users)db.update("DELETE FROM business_idempotency WHERE actor_user_id=? AND operation='PRIVATE_REVIEW_SUBMIT'",u);}
    private String path(Fixture f,long target){return "/me/teams/"+f.source().team()+"/reviews/"+target;}
    private String path(Fixture f){return path(f,f.b().user);}
    private Map<String,Object> command(){var b=new LinkedHashMap<String,Object>();b.put("policyVersion","P10_V1");b.put("confirmed",true);b.put("scores",new LinkedHashMap<>(Map.of("completion",1,"communication",2,"punctuality",3,"collaboration",4,"responsibility",5)));b.put("explanation","合成私有事实说明<script>非公开内容</script>");return b;}
    private void prepare(Fixture f)throws Exception{data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);}
    private int rows(Fixture f){return db.queryForObject("SELECT COUNT(*) FROM collaboration_reviews WHERE team_id=?",Integer.class,f.source().team());}
    @Test void openApiUsesPrivateSchemasAndNoEditingOperation()throws Exception{
        var response=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());var docs=json.readTree(response.body());var path=docs.get("paths").get("/api/v1/me/teams/{team}/reviews/{target}");assertTrue(path.has("get"));assertTrue(path.has("post"));assertFalse(path.has("patch"));
        var properties=docs.get("components").get("schemas").get("PrivateReviewReceipt").get("properties");assertEquals(Set.of("submitted","policyVersion","submittedAt"),properties.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
    }
    @Test void submitAndOwnReadSaveExactlyFiveAndPrivateText()throws Exception{
        var f=fixture();prepare(f);var b=command();var r=data(f.a().send("POST",path(f),b,key(),true),200);
        assertTrue(r.get("submitted").asBoolean());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success=1 AND version='70'",Integer.class));
        var own=data(f.a().send("GET",path(f),null,null,false),200);assertEquals(json.valueToTree(b.get("scores")),own.get("scores"));assertEquals(b.get("explanation"),own.get("explanation").asText());
        assertEquals(Set.of("policyVersion","submittedAt","scores","explanation"),own.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals(5,db.queryForObject("SELECT COUNT(*) FROM review_scores WHERE team_id=?",Integer.class,f.source().team()));
        assertEquals("ALREADY_REVIEWED",data(f.a().send("GET",path(f)+"/eligibility",null,null,false),200).get("state").asText());
    }
    @Test void recipientAndUnrelatedAdminNeverReadAuthorsSubmission()throws Exception{
        var f=fixture();prepare(f);data(f.a().send("POST",path(f),command(),key(),true),200);
        assertEquals(404,f.b().send("GET",path(f,f.a().user),null,null,false).statusCode());assertEquals(400,f.b().send("GET",path(f),null,null,false).statusCode());
        var c=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",c.user);data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
        assertEquals(404,c.send("GET",path(f),null,null,false).statusCode());assertEquals(404,c.send("POST",path(f),command(),key(),true).statusCode());var guest=new Client();guest.token();assertEquals(401,guest.send("GET",path(f),null,null,false).statusCode());
    }
    @Test void strictScoresConfirmationTextAndUnknownFieldsAreRejected()throws Exception{
        var f=fixture();prepare(f);
        for(Object n:List.of(0,6,"3",3.5,3.0,true)){var b=command();var scores=new LinkedHashMap<String,Object>();((Map<?,?>)b.get("scores")).forEach((k,v)->scores.put(k.toString(),v));scores.put("completion",n);b.put("scores",scores);assertEquals(400,f.a().send("POST",path(f),b,key(),true).statusCode());}
        for(Object n:List.of(false,"true",1)){var b=command();b.put("confirmed",n);assertEquals(400,f.a().send("POST",path(f),b,key(),true).statusCode());}
        for(String field:List.of("actorId","role","submittedAt")){var b=command();b.put(field,"ADMIN");assertEquals(400,f.a().send("POST",path(f),b,key(),true).statusCode());}
        var b=command();b.put("explanation",123);assertEquals(400,f.a().send("POST",path(f),b,key(),true).statusCode());
        b=command();b.put("explanation","字".repeat(1001));assertEquals(400,f.a().send("POST",path(f),b,key(),true).statusCode());assertEquals(0,rows(f));
    }
    @Test void missingScorePolicyKeyCsrfAndQueryFailWithoutWrites()throws Exception{
        var f=fixture();prepare(f);var b=command();b.put("scores",Map.of("completion",3));assertEquals(400,f.a().send("POST",path(f),b,key(),true).statusCode());
        b=command();b.put("policyVersion","OTHER");assertEquals(400,f.a().send("POST",path(f),b,key(),true).statusCode());
        assertEquals(400,f.a().send("POST",path(f),command(),null,true).statusCode());assertEquals(403,f.a().send("POST",path(f),command(),key(),false).statusCode());
        assertEquals(400,f.a().send("POST",path(f)+"?actorId=1",command(),key(),true).statusCode());assertEquals(0,rows(f));
    }
    @Test void notPreparedCoolingAndExpiredRejectAndEligibilityReflectsEnabled()throws Exception{
        var f=fixture();assertEquals(409,f.a().send("POST",path(f),command(),key(),true).statusCode());
        db.update("UPDATE competition_revisions SET ends_at=UTC_TIMESTAMP(6)-INTERVAL 1 DAY WHERE id=?",f.source().revision());prepare(f);
        assertEquals(409,f.a().send("POST",path(f),command(),key(),true).statusCode());
        var g=fixture();db.update("UPDATE team_memberships SET joined_at=UTC_TIMESTAMP(6)-INTERVAL 60 DAY WHERE team_id=?",g.source().team());db.update("UPDATE competition_revisions SET ends_at=UTC_TIMESTAMP(6)-INTERVAL 35 DAY WHERE id=?",g.source().revision());prepare(g);
        assertEquals(409,g.a().send("POST",path(g),command(),key(),true).statusCode());
        var h=fixture();prepare(h);assertTrue(data(h.a().send("GET",path(h)+"/eligibility",null,null,false),200).get("submissionAvailable").asBoolean());assertEquals(0,rows(h));
    }
    @Test void originalKeyReplaysAfterDeadlineAndChangedBodyOrNewKeyConflicts()throws Exception{
        var f=fixture();prepare(f);var b=command();String k=key();var r=data(f.a().send("POST",path(f),b,k,true),200);
        db.update("UPDATE review_cooperation_windows SET termination_at=termination_at-INTERVAL 60 DAY,threshold_reached_at=threshold_reached_at-INTERVAL 60 DAY,opens_at=opens_at-INTERVAL 60 DAY,closes_at=closes_at-INTERVAL 60 DAY WHERE team_id=?",f.source().team());
        assertEquals(r,data(f.a().send("POST",path(f),b,k,true),200));assertEquals(409,f.a().send("POST",path(f),b,key(),true).statusCode());
        var changed=command();changed.put("explanation","不同正文");assertEquals(409,f.a().send("POST",path(f),changed,k,true).statusCode());assertEquals(1,rows(f));
        var c=account();insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(?,?,?,'MEMBER',UTC_TIMESTAMP(6)-INTERVAL 12 DAY)",f.source().team(),f.source().scope(),c.user);
        assertEquals(409,f.a().send("POST",path(f,c.user),command(),k,true).statusCode());
    }
    @Test void incompleteLegacyRecordFailsClosedAndNeverInventsScores()throws Exception{
        var f=fixture();prepare(f);db.update("INSERT INTO collaboration_reviews(team_id,reviewer_id,reviewee_id,user_low_id,user_high_id,policy_version,submitted_at) VALUES(?,?,?,?,?,'P10_V1',UTC_TIMESTAMP(6))",f.source().team(),f.a().user,f.b().user,Math.min(f.a().user,f.b().user),Math.max(f.a().user,f.b().user));
        assertEquals(500,f.a().send("GET",path(f),null,null,false).statusCode());assertEquals(409,f.a().send("POST",path(f),command(),key(),true).statusCode());
    }
    @Test void scoreFailureAndReceiptFailureRollBackEverythingThenRetryWorks()throws Exception{
        var f=fixture();prepare(f);String k=key();doThrow(new IllegalStateException("synthetic score failure")).when(reviews).insertScore(anyLong(),anyLong(),anyLong(),eq("COLLABORATION"),anyInt());
        assertEquals(500,f.a().send("POST",path(f),command(),k,true).statusCode());reset(reviews);assertEquals(0,rows(f));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_scores WHERE team_id=?",Integer.class,f.source().team()));
        doThrow(new IllegalStateException("synthetic receipt failure")).when(privateReviews).remember(anyLong(),anyLong(),anyString(),anyString(),anyString());
        assertEquals(500,f.a().send("POST",path(f),command(),k,true).statusCode());reset(privateReviews);assertEquals(0,rows(f));data(f.a().send("POST",path(f),command(),k,true),200);assertEquals(1,rows(f));
    }
    @Test void concurrentSameKeyReplaysAndDifferentKeysHaveOneWinner()throws Exception{
        for(boolean sameKey:List.of(true,false)){
            var f=fixture();prepare(f);String a=key(),b=sameKey?a:key();var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
            try{var one=pool.submit(()->{gate.await();return f.a().send("POST",path(f),command(),a,true);});var two=pool.submit(()->{gate.await();return f.a().send("POST",path(f),command(),b,true);});gate.countDown();var r1=one.get(30,TimeUnit.SECONDS);var r2=two.get(30,TimeUnit.SECONDS);
                if(sameKey)assertEquals(data(r1,200),data(r2,200));else assertEquals(List.of(200,409),java.util.stream.Stream.of(r1.statusCode(),r2.statusCode()).sorted().toList());
            }finally{pool.shutdownNow();}assertEquals(1,rows(f));assertEquals(5,db.queryForObject("SELECT COUNT(*) FROM review_scores WHERE team_id=?",Integer.class,f.source().team()));
        }
    }
    @Test void bothDirectionsCanSubmitAndRemainPrivate()throws Exception{
        var f=fixture();prepare(f);var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{gate.await();return f.a().send("POST",path(f),command(),key(),true);});var b=pool.submit(()->{gate.await();return f.b().send("POST",path(f,f.a().user),command(),key(),true);});gate.countDown();data(a.get(30,TimeUnit.SECONDS),200);data(b.get(30,TimeUnit.SECONDS),200);}finally{pool.shutdownNow();}
        assertEquals(2,rows(f));assertEquals(10,db.queryForObject("SELECT COUNT(*) FROM review_scores WHERE team_id=?",Integer.class,f.source().team()));
    }
    @Test void archiveBlockDepartureAndSourceChangesPreserveFixedRight()throws Exception{
        var f=fixture();prepare(f);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",f.source().scope());db.update("UPDATE competition_revisions SET ends_at=NULL WHERE id=?",f.source().revision());
        db.update("INSERT INTO user_blocks VALUES(?,?,UTC_TIMESTAMP(6))",f.a().user,f.b().user);db.update("UPDATE team_memberships SET left_at=UTC_TIMESTAMP(6),end_action='EXITED',end_reason='合成离队' WHERE id=?",f.second());
        data(f.b().send("POST",path(f,f.a().user),command(),key(),true),200);assertEquals(1,rows(f));
    }
    @Test void disabledActorCannotReadOrReplayAndNoEditingRoutesExist()throws Exception{
        var f=fixture();prepare(f);String k=key();data(f.a().send("POST",path(f),command(),k,true),200);
        for(String method:List.of("PATCH","PUT","DELETE"))assertEquals(405,f.a().send(method,path(f),Map.of(),key(),true).statusCode());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.a().user);assertEquals(401,f.a().send("GET",path(f),null,null,false).statusCode());assertEquals(401,f.a().send("POST",path(f),command(),k,true).statusCode());
    }
    @Test void optionalTextAndUnicodeLimitAreExact()throws Exception{
        var f=fixture();prepare(f);var b=command();b.put("explanation","😀".repeat(1000));data(f.a().send("POST",path(f),b,key(),true),200);assertEquals(b.get("explanation"),data(f.a().send("GET",path(f),null,null,false),200).get("explanation").asText());
        var g=fixture();prepare(g);b=command();b.remove("explanation");data(g.a().send("POST",path(g),b,key(),true),200);assertTrue(data(g.a().send("GET",path(g),null,null,false),200).get("explanation").isNull());
    }
}
