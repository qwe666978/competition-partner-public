package com.competitionpartner;

import com.competitionpartner.modules.review.mapper.ReviewSharingMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.private-reviews.enabled=true","app.review-score-sharing.enabled=true",
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewSharingApiIT extends CooperationWindowApiTestSupport {
    @MockitoSpyBean ReviewSharingMapper sharing;
    @MockitoSpyBean java.time.Clock time;
    @org.springframework.beans.factory.annotation.Autowired org.mybatis.spring.SqlSessionTemplate sqlSession;
    @AfterEach void cleanupSharing(){
        reset(sharing,time);
        for(var s:sources){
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
    private Map<String,Object> grantBody(long version,boolean allowed){return new LinkedHashMap<>(Map.of("policyVersion","RECIPIENT_SCORES_V1","expectedVersion",version,"allowScores",allowed,"confirmed",true));}
    private Map<String,Object> scoreBody(){return Map.of("policyVersion","P10_V1","confirmed",true,"scores",Map.of("completion",1,"communication",2,"punctuality",3,"collaboration",4,"responsibility",5),"explanation","合成私有说明不得展示<script>private</script>");}
    private Fixture oneWay()throws Exception{
        var f=fixture();data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);
        data(f.a().send("POST",review(f,f.b().user),scoreBody(),key(),true),200);return f;
    }
    private void reverse(Fixture f)throws Exception{data(f.b().send("POST",review(f,f.a().user),scoreBody(),key(),true),200);}
    private void allow(Fixture f)throws Exception{data(f.a().send("POST",grant(f),grantBody(0,true),key(),true),200);}
    private void closeWindow(Fixture f){db.update("UPDATE review_cooperation_windows SET threshold_reached_at=threshold_reached_at-INTERVAL 60 DAY,termination_at=termination_at-INTERVAL 60 DAY,opens_at=opens_at-INTERVAL 60 DAY,closes_at=closes_at-INTERVAL 60 DAY WHERE team_id=?",f.source().team());}
    @Test void legacyDefaultsRemainPrivateAndHiddenStatesAreUniform()throws Exception{
        var f=oneWay();var absent=f.a().send("GET",received(f,f.b().user),null,null,false);
        var unshared=f.b().send("GET",received(f,f.a().user),null,null,false);
        assertEquals(404,absent.statusCode());assertEquals(404,unshared.statusCode());
        var absentBody=json.readTree(absent.body());var hiddenBody=json.readTree(unshared.body());
        for(String field:List.of("code","message","fieldErrors"))assertEquals(absentBody.get(field),hiddenBody.get(field));
        assertEquals(Set.of("code","message","fieldErrors","requestId"),hiddenBody.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertFalse(hiddenBody.get("requestId").asText().isBlank());
        var settings=data(f.a().send("GET",grant(f),null,null,false),200);
        assertFalse(settings.get("allowScores").asBoolean());assertEquals(0,settings.get("version").asLong());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_score_sharing",Integer.class));
        reverse(f);assertEquals(404,f.b().send("GET",received(f,f.a().user),null,null,false).statusCode());
    }
    @Test void explicitGrantAndBothSubmissionsExposeOnlyFiveScores()throws Exception{
        var f=oneWay();allow(f);
        assertEquals(404,f.b().send("GET",received(f,f.a().user),null,null,false).statusCode());
        reverse(f);var response=f.b().send("GET",received(f,f.a().user),null,null,false);assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));var received=data(response,200);
        assertEquals(Set.of("scores","notice"),received.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals(json.valueToTree(scoreBody().get("scores")),received.get("scores"));assertTrue(received.get("notice").asText().contains("作者单独授权"));
        assertFalse(received.toString().contains("合成私有说明"));assertEquals(404,f.a().send("GET",received(f,f.b().user),null,null,false).statusCode());
        var own=data(f.a().send("GET",review(f,f.b().user),null,null,false),200);assertEquals(scoreBody().get("explanation"),own.get("explanation").asText());
    }
    @Test void oneSidedOpensAfterFixedCloseOnlyWithConsent()throws Exception{
        var f=oneWay();closeWindow(f);
        assertEquals(404,f.b().send("GET",received(f,f.a().user),null,null,false).statusCode());
        allow(f);data(f.b().send("GET",received(f,f.a().user),null,null,false),200);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM collaboration_reviews WHERE team_id=? AND reviewer_id=?",Integer.class,f.source().team(),f.b().user));
    }
    @Test void revokeStopsReadsAndOldSuccessfulKeyNeverReenables()throws Exception{
        var f=oneWay();reverse(f);String k=key();var first=data(f.a().send("POST",grant(f),grantBody(0,true),k,true),200);
        data(f.b().send("GET",received(f,f.a().user),null,null,false),200);
        var second=data(f.a().send("POST",grant(f),grantBody(1,false),key(),true),200);assertEquals(2,second.get("version").asLong());
        assertEquals(first,data(f.a().send("POST",grant(f),grantBody(0,true),k,true),200));
        assertEquals(404,f.b().send("GET",received(f,f.a().user),null,null,false).statusCode());
        assertFalse(data(f.a().send("GET",grant(f),null,null,false),200).get("allowScores").asBoolean());
        assertEquals(409,f.a().send("POST",grant(f),grantBody(0,true),key(),true).statusCode());
        assertEquals(409,f.a().send("POST",grant(f),grantBody(0,false),k,true).statusCode());
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM review_score_sharing_commands WHERE team_id=?",Integer.class,f.source().team()));
    }
    @Test void rolesHistorySelfAndQueryCannotBypassObjectAuthorization()throws Exception{
        var f=oneWay();reverse(f);allow(f);var c=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",c.user);
        data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
        for(String p:List.of(grant(f),received(f,f.a().user))){assertEquals(404,c.send("GET",p,null,null,false).statusCode());assertEquals(401,new Client().send("GET",p,null,null,false).statusCode());}
        assertEquals(400,f.b().send("GET",received(f,f.b().user),null,null,false).statusCode());
        assertEquals(400,f.b().send("POST",grant(f),grantBody(0,true),key(),true).statusCode());
        assertEquals(400,f.b().send("GET",received(f,f.a().user)+"?actorId="+f.a().user,null,null,false).statusCode());
        assertEquals(400,f.a().send("GET",grant(f)+"?role=ADMIN",null,null,false).statusCode());
    }
    @Test void confirmationStrictTypesVersionPolicyKeyAndCsrfAreRequired()throws Exception{
        var f=oneWay();
        for(Object value:List.of("true",1,false)){var b=grantBody(0,true);b.put("confirmed",value);assertEquals(400,f.a().send("POST",grant(f),b,key(),true).statusCode());}
        for(Object value:List.of("true",1)){var b=grantBody(0,true);b.put("allowScores",value);assertEquals(400,f.a().send("POST",grant(f),b,key(),true).statusCode());}
        for(Object value:List.of("0",0.0,-1,9007199254740991L)){var b=grantBody(0,true);b.put("expectedVersion",value);assertEquals(400,f.a().send("POST",grant(f),b,key(),true).statusCode());}
        for(String name:List.of("policyVersion","expectedVersion","confirmed","allowScores")){var b=grantBody(0,true);b.remove(name);assertEquals(400,f.a().send("POST",grant(f),b,key(),true).statusCode());}
        var b=grantBody(0,true);b.put("policyVersion","OTHER");assertEquals(400,f.a().send("POST",grant(f),b,key(),true).statusCode());
        b=grantBody(0,true);b.put("actorId",f.b().user);assertEquals(400,f.a().send("POST",grant(f),b,key(),true).statusCode());
        assertEquals(400,f.a().send("POST",grant(f),grantBody(0,true),null,true).statusCode());assertEquals(403,f.a().send("POST",grant(f),grantBody(0,true),key(),false).statusCode());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_score_sharing",Integer.class));
    }
    @Test void noOwnReviewCannotCreateConsentAndNoEditingReceivedRoute()throws Exception{
        var f=fixture();assertEquals(404,f.a().send("GET",grant(f),null,null,false).statusCode());assertEquals(404,f.a().send("POST",grant(f),grantBody(0,true),key(),true).statusCode());
        for(String method:List.of("POST","PUT","PATCH","DELETE"))assertEquals(405,f.b().send(method,received(f,f.a().user),Map.of(),key(),true).statusCode());
    }
    @Test void receiptFailureRollsBackConsentAndAuditThenOriginalRequestWorks()throws Exception{
        var f=oneWay();String k=key();doThrow(new IllegalStateException("synthetic audit failure")).when(sharing).remember(anyLong(),anyLong(),anyLong(),anyString(),anyString(),anyBoolean(),anyLong(),any());
        assertEquals(500,f.a().send("POST",grant(f),grantBody(0,true),k,true).statusCode());reset(sharing);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_score_sharing",Integer.class));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_score_sharing_commands",Integer.class));
        data(f.a().send("POST",grant(f),grantBody(0,true),k,true),200);
    }
    @Test void concurrentSameKeyReplaysAndDifferentKeysSerializeVersion()throws Exception{
        for(boolean same:List.of(true,false)){
            var f=oneWay();String a=key(),b=same?a:key();var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
            try{var one=pool.submit(()->{gate.await();return f.a().send("POST",grant(f),grantBody(0,true),a,true);});var two=pool.submit(()->{gate.await();return f.a().send("POST",grant(f),grantBody(0,true),b,true);});gate.countDown();var x=one.get(30,TimeUnit.SECONDS);var y=two.get(30,TimeUnit.SECONDS);
                if(same)assertEquals(data(x,200),data(y,200));else assertEquals(List.of(200,409),java.util.stream.Stream.of(x.statusCode(),y.statusCode()).sorted().toList());
            }finally{pool.shutdownNow();}
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM review_score_sharing_commands WHERE team_id=?",Integer.class,f.source().team()));
        }
    }
    @Test void readAlreadyInProgressRechecksConsentInSingleFreshStatement()throws Exception{
        var f=oneWay();reverse(f);allow(f);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        // Run the actual registered mapper SQL in this transaction after the barrier.
        // MyBatis mapper methods are abstract, so Mockito.callRealMethod is not applicable.
        doAnswer(inv->{entered.countDown();if(!release.await(20,TimeUnit.SECONDS))throw new IllegalStateException("synthetic gate timeout");return sqlSession.selectList("com.competitionpartner.modules.review.mapper.ReviewSharingMapper.received",Map.of("team",inv.getArgument(0),"actor",inv.getArgument(1),"author",inv.getArgument(2),"now",inv.getArgument(3)));}).when(sharing).received(anyLong(),anyLong(),anyLong(),any());
        try{var waiting=pool.submit(()->f.b().send("GET",received(f,f.a().user),null,null,false));assertTrue(entered.await(10,TimeUnit.SECONDS));data(f.a().send("POST",grant(f),grantBody(1,false),key(),true),200);release.countDown();assertEquals(404,waiting.get(20,TimeUnit.SECONDS).statusCode());}
        finally{release.countDown();pool.shutdownNow();}
    }
    @Test void disabledAuthorHidesSharingAndDisabledRecipientCannotRead()throws Exception{
        var f=oneWay();reverse(f);allow(f);db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.a().user);
        assertEquals(404,f.b().send("GET",received(f,f.a().user),null,null,false).statusCode());assertEquals(401,f.a().send("GET",grant(f),null,null,false).statusCode());
        db.update("UPDATE users SET status='ACTIVE' WHERE id=?",f.a().user);db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.b().user);
        assertEquals(401,f.b().send("GET",received(f,f.a().user),null,null,false).statusCode());
    }
    @Test void missingDimensionFailsClosedRatherThanShowingPartialScores()throws Exception{
        var f=oneWay();reverse(f);allow(f);db.update("DELETE FROM review_scores WHERE team_id=? AND reviewer_id=? AND dimension='COMPLETION'",f.source().team(),f.a().user);
        assertEquals(500,f.b().send("GET",received(f,f.a().user),null,null,false).statusCode());
    }
    @Test void exactCloseBoundaryNeverRoundsAnEarlyNanosecondIntoDisclosure()throws Exception{
        var f=oneWay();allow(f);var close=db.queryForObject("SELECT closes_at FROM review_cooperation_windows WHERE team_id=?",java.sql.Timestamp.class,f.source().team()).toInstant();
        doReturn(close.minusNanos(1)).when(time).instant();assertEquals(404,f.b().send("GET",received(f,f.a().user),null,null,false).statusCode());
        doReturn(close).when(time).instant();data(f.b().send("GET",received(f,f.a().user),null,null,false),200);
    }
    @Test void originalKeyCannotBeUsedForAnotherAuthorizedDirection()throws Exception{
        var f=oneWay();String k=key();data(f.a().send("POST",grant(f),grantBody(0,true),k,true),200);
        var c=account();insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(?,?,?,'MEMBER',UTC_TIMESTAMP(6)-INTERVAL 12 DAY)",f.source().team(),f.source().scope(),c.user);
        data(f.a().send("POST",url(f,c.user),body(),key(),true),200);data(f.a().send("POST",review(f,c.user),scoreBody(),key(),true),200);
        assertEquals(409,f.a().send("POST",review(f,c.user)+"/score-sharing",grantBody(0,true),k,true).statusCode());
        assertFalse(data(f.a().send("GET",review(f,c.user)+"/score-sharing",null,null,false),200).get("allowScores").asBoolean());
    }
    @Test void databaseConstraintsProtectConsentAndAudit()throws Exception{
        var f=oneWay();allow(f);long team=f.source().team();
        for(String change:List.of("allow_scores=2","version=0","policy_version='OTHER'"))assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE review_score_sharing SET "+change+" WHERE team_id=?",team));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE review_score_sharing_commands SET confirmed=0 WHERE team_id=?",team));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("DELETE FROM review_score_sharing WHERE team_id=?",team));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("DELETE FROM collaboration_reviews WHERE team_id=?",team));
        assertEquals(1,db.queryForObject("SELECT version FROM review_score_sharing WHERE team_id=?",Integer.class,team));
    }
    @Test void openApiDocumentsSeparateMinimalRecipientAndConsentSchemas()throws Exception{
        var response=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());var api=json.readTree(response.body());var recipient=api.get("paths").get("/api/v1/me/teams/{team}/received-reviews/{author}");assertTrue(recipient.has("get"));assertFalse(recipient.has("post"));
        var fields=api.get("components").get("schemas").get("ReceivedReviewScores").get("properties");assertEquals(Set.of("scores","notice"),fields.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
    }
}
