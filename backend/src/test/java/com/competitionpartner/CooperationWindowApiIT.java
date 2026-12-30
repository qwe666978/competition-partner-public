package com.competitionpartner;

import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class CooperationWindowApiIT extends CooperationWindowApiTestSupport {
    @Test void openApiUsesDedicatedWindowSchemasAndBothOperations() throws Exception {
        var response=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(
            java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());var docs=json.readTree(response.body());
        var path=docs.get("paths").get("/api/v1/me/teams/{team}/cooperation-windows/{target}");
        assertTrue(path.has("get"));assertTrue(path.has("post"));
        assertEquals("#/components/schemas/CooperationWindowPrepare",path.get("post").get("requestBody").get("content").get("application/json").get("schema").get("$ref").asText());
        assertEquals(Set.of("prepared","policyVersion","terminationAt","opensAt","closesAt"),docs.get("components").get("schemas").get("CooperationWindowReceipt").get("properties").properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
    }
    @Test void getIsReadOnlyAndPostCreatesMinimalSharedWindow() throws Exception {
        var f=fixture();var p=url(f,f.b().user);
        assertEquals("NOT_PREPARED",data(f.a().send("GET",p,null,null,false),200).get("state").asText());assertEquals(0,count(f));
        var r=data(f.a().send("POST",p,body(),key(),true),200);
        assertEquals(f.end(),Instant.parse(r.get("terminationAt").asText()));assertEquals(f.end().plus(Duration.ofDays(30)),Instant.parse(r.get("closesAt").asText()));
        assertEquals(Set.of("prepared","policyVersion","terminationAt","opensAt","closesAt"),r.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        var view=data(f.b().send("GET",url(f,f.a().user),null,null,false),200);assertEquals("WINDOW_OPEN",view.get("state").asText());
        assertEquals(Set.of("state","policyVersion","terminationAt","opensAt","closesAt"),view.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));assertEquals(1,count(f));
    }
    @Test void outsiderAndAdministratorCannotReadOrPrepareOthersWindow() throws Exception {
        var f=fixture();var c=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",c.user);
        data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
        assertEquals(404,c.send("GET",url(f,f.b().user),null,null,false).statusCode());assertEquals(404,c.send("POST",url(f,f.b().user),body(),key(),true).statusCode());
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET",url(f,f.b().user),null,null,false).statusCode());assertEquals(0,count(f));
    }
    @Test void csrfConfirmationPolicyIdentityAndQueriesAreStrict() throws Exception {
        var f=fixture();var p=url(f,f.b().user);
        assertEquals(403,f.a().send("POST",p,body(),key(),false).statusCode());
        for(Object value:List.of(false,"true",1)){var b=body();b.put("confirmed",value);assertEquals(400,f.a().send("POST",p,b,key(),true).statusCode());}
        var wrong=body();wrong.put("policyVersion","OTHER");assertEquals(400,f.a().send("POST",p,wrong,key(),true).statusCode());
        for(String field:List.of("actorId","role","opensAt","sourceRevisionId")){var b=body();b.put(field,"ADMIN");assertEquals(400,f.a().send("POST",p,b,key(),true).statusCode());}
        assertEquals(400,f.a().send("GET",p+"?actorId=1",null,null,false).statusCode());
        assertEquals(400,f.a().send("POST",url(f,f.a().user),body(),key(),true).statusCode());
        assertEquals(400,f.a().send("POST",p,body(),null,true).statusCode());assertEquals(0,count(f));
    }
    @Test void disabledActorCannotReadPrepareOrReplay() throws Exception {
        var f=fixture();String k=key();data(f.a().send("POST",url(f,f.b().user),body(),k,true),200);
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.a().user);
        assertEquals(401,f.a().send("GET",url(f,f.b().user),null,null,false).statusCode());assertEquals(401,f.a().send("POST",url(f,f.b().user),body(),k,true).statusCode());
    }
    @Test void insufficientAndOngoingFactsDoNotSaveWindowOrReceipt() throws Exception {
        var f=fixture();db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",Timestamp.from(f.end().minus(Duration.ofHours(1))),f.source().team());
        assertEquals(409,f.a().send("POST",url(f,f.b().user),body(),key(),true).statusCode());assertEquals(0,count(f));
        db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",Timestamp.from(f.start()),f.source().team());
        db.update("UPDATE competition_revisions SET ends_at=NULL WHERE id=?",f.source().revision());
        assertEquals(409,f.a().send("POST",url(f,f.b().user),body(),key(),true).statusCode());assertEquals(0,count(f));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='REVIEW_WINDOW_PREPARE'",Integer.class,f.a().user));
    }
    @Test void boundSourceNotLatestPublicSourceIsUsedAndLaterMigrationDoesNotReset() throws Exception {
        var f=fixture();long newer=insert("INSERT INTO competition_revisions(scope_id,revision_no,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,ends_at) VALUES(?,2,?,'合成新版','TECHNOLOGY','TEAM',2,5,'ONLINE','UTC','APPROVED',?)",f.source().scope(),f.a().user,Timestamp.from(f.end().plus(Duration.ofDays(1))));
        db.update("UPDATE competition_scopes SET approved_revision_id=?,current_revision_id=? WHERE id=?",newer,newer,f.source().scope());
        var r=data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);assertEquals(f.end(),Instant.parse(r.get("terminationAt").asText()));
        db.update("UPDATE teams SET working_revision_id=? WHERE id=?",newer,f.source().team());
        assertEquals(r,data(f.b().send("POST",url(f,f.a().user),body(),key(),true),200));assertEquals(1,count(f));
    }
    @Test void migrationBeforeFirstPreparationUsesNewBoundSource() throws Exception {
        var f=fixture();var end=f.end().minus(Duration.ofDays(1));long newer=insert("INSERT INTO competition_revisions(scope_id,revision_no,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,ends_at) VALUES(?,2,?,'合成迁移版','TECHNOLOGY','TEAM',2,5,'ONLINE','UTC','APPROVED',?)",f.source().scope(),f.a().user,Timestamp.from(end));
        db.update("UPDATE teams SET working_revision_id=? WHERE id=?",newer,f.source().team());
        var r=data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);assertEquals(end,Instant.parse(r.get("terminationAt").asText()));
    }
    @Test void archiveBlockAndPrivateProfilesDoNotCancelHistoricalPreparation() throws Exception {
        var f=fixture();db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",f.source().scope());
        db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,UTC_TIMESTAMP(6))",f.a().user,f.b().user);
        data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);assertEquals(1,count(f));
    }
    @Test void exactReceiptSurvivesSourceChangeAndKeyCannotSwitchTarget() throws Exception {
        var f=fixture();String k=key();var r=data(f.a().send("POST",url(f,f.b().user),body(),k,true),200);
        db.update("UPDATE competition_revisions SET ends_at=NULL WHERE id=?",f.source().revision());
        assertEquals(r,data(f.a().send("POST",url(f,f.b().user),body(),k,true),200));
        var c=account();insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(?,?,?,'MEMBER',?)",f.source().team(),f.source().scope(),c.user,Timestamp.from(f.start()));
        assertEquals(409,f.a().send("POST",url(f,c.user),body(),k,true).statusCode());assertEquals(1,count(f));
    }
    @Test void receiptFailureRollsBackWindowThenOriginalRequestCanRetry() throws Exception {
        var f=fixture();String k=key();doThrow(new IllegalStateException("synthetic receipt failure")).when(windows).remember(anyLong(),anyLong(),anyString(),anyString(),anyString());
        assertEquals(500,f.a().send("POST",url(f,f.b().user),body(),k,true).statusCode());reset(windows);assertEquals(0,count(f));
        data(f.a().send("POST",url(f,f.b().user),body(),k,true),200);assertEquals(1,count(f));
    }
    @Test void oppositeConcurrentPreparationsShareOneWindowAndTwoReceipts() throws Exception {
        var f=fixture();var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{gate.await();return f.a().send("POST",url(f,f.b().user),body(),key(),true);});var b=pool.submit(()->{gate.await();return f.b().send("POST",url(f,f.a().user),body(),key(),true);});gate.countDown();assertEquals(data(a.get(30,TimeUnit.SECONDS),200),data(b.get(30,TimeUnit.SECONDS),200));}finally{pool.shutdownNow();}
        assertEquals(1,count(f));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE target_id=? AND operation='REVIEW_WINDOW_PREPARE'",Integer.class,f.source().team()));
    }
    @Test void expiredWindowsRemainExpiredAndPreparationDoesNotClaimScoringEligibility() throws Exception {
        var f=fixture();var now=Instant.now();db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",Timestamp.from(now.minus(Duration.ofDays(60))),f.source().team());
        db.update("UPDATE competition_revisions SET ends_at=? WHERE id=?",Timestamp.from(now.minus(Duration.ofDays(35))),f.source().revision());
        data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);
        assertEquals("WINDOW_EXPIRED",data(f.a().send("GET",url(f,f.b().user),null,null,false),200).get("state").asText());
    }
    @Test void sameActorSameKeyConcurrentRetryReturnsOneReceipt() throws Exception {
        var f=fixture();String k=key();var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        Callable<java.net.http.HttpResponse<String>> send=()->{gate.await();return f.a().send("POST",url(f,f.b().user),body(),k,true);};
        try{var a=pool.submit(send);var b=pool.submit(send);gate.countDown();assertEquals(data(a.get(30,TimeUnit.SECONDS),200),data(b.get(30,TimeUnit.SECONDS),200));}finally{pool.shutdownNow();}
        assertEquals(1,count(f));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='REVIEW_WINDOW_PREPARE'",Integer.class,f.a().user));
    }
    @Test void formerMemberCanPrepareUsingDepartureWhenEventEndIsUnknown() throws Exception {
        var f=fixture();db.update("UPDATE competition_revisions SET ends_at=NULL WHERE id=?",f.source().revision());
        db.update("UPDATE team_memberships SET left_at=?,end_action='EXITED',end_reason='合成历史离队' WHERE id=?",Timestamp.from(f.end()),f.second());
        var r=data(f.b().send("POST",url(f,f.a().user),body(),key(),true),200);
        assertEquals(f.end(),Instant.parse(r.get("terminationAt").asText()));
        assertEquals("WINDOW_OPEN",data(f.b().send("GET",url(f,f.a().user),null,null,false),200).get("state").asText());
    }
}
