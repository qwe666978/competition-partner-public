package com.competitionpartner;

import com.competitionpartner.modules.review.mapper.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.review-appeals.enabled=true","app.review-appeal-access.enabled=true",
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewAppealAccessApiIT extends ReviewAppealAccessTestSupport {
    @MockitoSpyBean ReviewAppealAccessMapper tasks;
    @MockitoSpyBean ReviewStorageMapper reviewStorage;
    @AfterEach void resetAccess(){reset(tasks,reviewStorage);}
    Set<String> fields(JsonNode n){return n.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());}
    long count(String table,Case c){return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE appeal_id=?",Long.class,c.id());}
    @Test void defaultClosedGrantQueueClaimAndLeastDetail()throws Exception{
        var c=submitted();var r=reviewer("MODERATOR");
        var off=data(c.f().b().send("GET",own(c),null,null,false),200);assertFalse(off.get("allowReview").asBoolean());assertEquals(0,off.get("version").asLong());
        assertEquals(0,data(r.send("GET","/admin/review-appeal-tasks",null,null,false),200).get("total").asInt());
        assertEquals(404,r.send("GET",task(c),null,null,false).statusCode());authorize(c);
        var list=data(r.send("GET","/admin/review-appeal-tasks",null,null,false),200);
        assertEquals(1,list.get("total").asInt());assertEquals(Set.of("id","submittedAt","state"),fields(list.get("items").get(0)));
        assertEquals(404,r.send("GET",task(c),null,null,false).statusCode());
        String k=key();var receipt=data(r.send("POST",task(c)+"/claim",claimBody(),k,true),200);
        assertEquals(receipt,data(r.send("POST",task(c)+"/claim",claimBody(),k,true),200));assertEquals(1,count("review_appeal_assignments",c));
        var detail=data(r.send("GET",task(c),null,null,false),200);
        assertEquals(Set.of("task","reason","scores","memberFacts","notice"),fields(detail));assertEquals("合成私有申诉理由",detail.get("reason").asText());
        assertEquals(5,detail.get("scores").size());assertTrue(detail.get("memberFacts").get("sameTeamHistoryRecorded").asBoolean());
        assertEquals(Set.of("policyVersion","sameTeamHistoryRecorded","minimumOverlapSatisfied"),fields(detail.get("memberFacts")));
        assertFalse(detail.toString().contains("合成作者私有事实说明"));assertFalse(detail.toString().contains("ownerId"));assertFalse(detail.toString().contains("email"));
        assertEquals("SUBMITTED",db.queryForObject("SELECT state FROM review_appeals WHERE id=?",String.class,c.id()));
        assertEquals(1,data(r.send("GET","/admin/review-appeal-tasks?scope=MINE",null,null,false),200).get("total").asInt());
    }
    @Test void revokeBlocksClaimAndReadingRetainsAssignmentOnRegrant()throws Exception{
        var c=submitted();var r=reviewer("ADMIN");var other=reviewer("MODERATOR");authorize(c);
        data(c.f().b().send("POST",own(c),grant(1,false),key(),true),200);
        assertEquals(404,r.send("POST",task(c)+"/claim",claimBody(),key(),true).statusCode());assertEquals(0,count("review_appeal_assignments",c));
        data(c.f().b().send("POST",own(c),grant(2,true),key(),true),200);String k=key();
        var original=data(r.send("POST",task(c)+"/claim",claimBody(),k,true),200);
        data(c.f().b().send("POST",own(c),grant(3,false),key(),true),200);
        assertEquals(404,r.send("GET",task(c),null,null,false).statusCode());assertEquals(404,r.send("HEAD",task(c),null,null,false).statusCode());
        assertEquals(404,r.send("POST",task(c)+"/claim",claimBody(),k,true).statusCode());assertEquals(1,count("review_appeal_assignments",c));
        data(c.f().b().send("POST",own(c),grant(4,true),key(),true),200);
        assertEquals(409,other.send("POST",task(c)+"/claim",claimBody(),key(),true).statusCode());
        assertEquals(404,other.send("GET",task(c),null,null,false).statusCode());
        assertEquals(original,data(r.send("POST",task(c)+"/claim",claimBody(),k,true),200));data(r.send("GET",task(c),null,null,false),200);
    }
    @Test void oldAuthorizationReceiptCannotResurrectPermission()throws Exception{
        var c=submitted();String k=key();var body=grant(0,true);var first=data(c.f().b().send("POST",own(c),body,k,true),200);
        data(c.f().b().send("POST",own(c),grant(1,false),key(),true),200);
        assertEquals(first,data(c.f().b().send("POST",own(c),body,k,true),200));assertFalse(data(c.f().b().send("GET",own(c),null,null,false),200).get("allowReview").asBoolean());
        assertEquals(409,c.f().b().send("POST",own(c),grant(0,false),k,true).statusCode());
        assertEquals(409,c.f().b().send("POST",own(c),grant(0,true),key(),true).statusCode());
        db.update("UPDATE review_score_disclosures SET first_displayed_at=UTC_TIMESTAMP(6)-INTERVAL 20 DAY WHERE team_id=?",c.f().source().team());
        data(c.f().b().send("POST",own(c),grant(2,true),key(),true),200);
    }
    @Test void authorStoppedRevokedScoresAndBlockDoNotEraseGrantedAppeal()throws Exception{
        var c=submitted();var r=reviewer("MODERATOR");authorize(c);data(r.send("POST",task(c)+"/claim",claimBody(),key(),true),200);
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.f().a().user);
        db.update("UPDATE review_score_sharing SET allow_scores=0 WHERE team_id=?",c.f().source().team());
        db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,UTC_TIMESTAMP(6))",c.f().b().user,c.f().a().user);
        data(r.send("GET",task(c),null,null,false),200);
        assertEquals("合成私有申诉理由",data(c.f().b().send("GET",root(c),null,null,false),200).get("reason").asText());
    }
    @Test void rolesSelfReviewAndUnassignedAdministratorsCannotBypass()throws Exception{
        var c=submitted();authorize(c);var r=reviewer("MODERATOR");var other=reviewer("ADMIN");
        assertEquals(403,c.f().b().send("GET","/admin/review-appeal-tasks",null,null,false).statusCode());
        assertEquals(404,other.send("GET",task(c),null,null,false).statusCode());
        promote(c.f().a(),"ADMIN");promote(c.f().b(),"MODERATOR");
        for(var self:List.of(c.f().a(),c.f().b())){
            assertEquals(0,data(self.send("GET","/admin/review-appeal-tasks",null,null,false),200).get("total").asInt());
            assertEquals(404,self.send("POST",task(c)+"/claim",claimBody(),key(),true).statusCode());
        }
        assertEquals(404,other.send("GET",own(c),null,null,false).statusCode());
        data(r.send("POST",task(c)+"/claim",claimBody(),key(),true),200);assertEquals(404,other.send("GET",task(c),null,null,false).statusCode());
        var guest=new Client();assertEquals(401,guest.send("GET",task(c),null,null,false).statusCode());
        db.update("DELETE FROM user_roles WHERE user_id=? AND role='MODERATOR'",r.user);assertEquals(401,r.send("GET",task(c),null,null,false).statusCode());
    }
    @Test void ownerDisableStopsNewPrivateAccess()throws Exception{
        var c=submitted();var r=reviewer("MODERATOR");authorize(c);data(r.send("POST",task(c)+"/claim",claimBody(),key(),true),200);
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.f().b().user);
        assertEquals(404,r.send("GET",task(c),null,null,false).statusCode());assertEquals(0,data(r.send("GET","/admin/review-appeal-tasks?scope=MINE",null,null,false),200).get("total").asInt());
        assertEquals(401,c.f().b().send("GET",own(c),null,null,false).statusCode());
    }
    @Test void strictBodyCsrfAndBoundedQueryContracts()throws Exception{
        var c=submitted();var r=reviewer("ADMIN");
        assertEquals(403,c.f().b().send("POST",own(c),grant(0,true),key(),false).statusCode());
        for(String field:List.of("allowReview","confirmed","expectedVersion")){var bad=grant(0,true);bad.put(field,"true");assertEquals(400,c.f().b().send("POST",own(c),bad,key(),true).statusCode());}
        var extra=grant(0,true);extra.put("actor",c.f().b().user);assertEquals(400,c.f().b().send("POST",own(c),extra,key(),true).statusCode());
        assertEquals(400,c.f().b().send("GET",own(c)+"?actor=1",null,null,false).statusCode());
        for(String query:List.of("scope=ALL","size=51","page=0","page=1&page=2","userId=1","page=1000001"))assertEquals(400,r.send("GET","/admin/review-appeal-tasks?"+query,null,null,false).statusCode());
        authorize(c);assertEquals(403,r.send("POST",task(c)+"/claim",claimBody(),key(),false).statusCode());
        assertEquals(400,r.send("POST",task(c)+"/claim",Map.of("policyVersion","REVIEW_APPEAL_ACCESS_V1","confirmed","true"),key(),true).statusCode());
        assertEquals(400,r.send("POST",task(c)+"/claim",claimBody(),"short",true).statusCode());
        assertEquals(400,r.send("GET","/admin/review-appeal-tasks/invalid",null,null,false).statusCode());
    }
    @Test void auditFailuresRollbackGrantClaimAndSuppressPrivateResponse()throws Exception{
        var c=submitted();var r=reviewer("MODERATOR");
        doThrow(new IllegalStateException("injected audit failure")).when(tasks).audit(eq(c.id()),anyLong(),eq("GRANT"),any(Instant.class));
        assertEquals(500,c.f().b().send("POST",own(c),grant(0,true),key(),true).statusCode());assertEquals(0,count("review_appeal_authorizations",c));reset(tasks);authorize(c);
        doThrow(new IllegalStateException("injected audit failure")).when(tasks).audit(eq(c.id()),anyLong(),eq("CLAIM"),any(Instant.class));
        assertEquals(500,r.send("POST",task(c)+"/claim",claimBody(),key(),true).statusCode());assertEquals(0,count("review_appeal_assignments",c));assertEquals(0,count("review_appeal_claim_commands",c));reset(tasks);
        data(r.send("POST",task(c)+"/claim",claimBody(),key(),true),200);
        doThrow(new IllegalStateException("injected audit failure")).when(tasks).audit(eq(c.id()),anyLong(),eq("DETAIL"),any(Instant.class));
        var response=r.send("GET",task(c),null,null,false);assertEquals(500,response.statusCode());assertFalse(response.body().contains("合成私有申诉理由"));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_appeal_access_audit WHERE appeal_id=? AND action='DETAIL'",Integer.class,c.id()));
    }
    @Test void concurrentIndependentClaimsAndSameKeyRetriesAreConsistent()throws Exception{
        for(boolean same:List.of(false,true)){
            var c=submitted();authorize(c);var a=reviewer("MODERATOR");var b=same?a:reviewer("ADMIN");var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);String k=key();
            try{var x=pool.submit(()->{gate.await();return a.send("POST",task(c)+"/claim",claimBody(),k,true);});var y=pool.submit(()->{gate.await();return b.send("POST",task(c)+"/claim",claimBody(),same?k:key(),true);});gate.countDown();var one=x.get(30,TimeUnit.SECONDS);var two=y.get(30,TimeUnit.SECONDS);
                if(same)assertEquals(data(one,200),data(two,200));else assertEquals(List.of(200,409),java.util.stream.Stream.of(one.statusCode(),two.statusCode()).sorted().toList());
            }finally{pool.shutdownNow();}
            assertEquals(1,count("review_appeal_assignments",c));assertEquals(1,count("review_appeal_claim_commands",c));
        }
    }
    @Test void headChecksAccessButNeverReadsPrivateBody()throws Exception{
        var c=submitted();var r=reviewer("ADMIN");authorize(c);data(r.send("POST",task(c)+"/claim",claimBody(),key(),true),200);reset(tasks,reviewStorage);
        var response=r.send("HEAD",task(c),null,null,false);assertEquals(200,response.statusCode());assertEquals("",response.body());
        verify(tasks,never()).reason(anyString());verify(reviewStorage,never()).scores(anyLong(),anyLong(),anyLong());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM review_appeal_access_audit WHERE appeal_id=? AND action='HEAD'",Integer.class,c.id()));
    }
    @Test void readAndRevocationSerializeInBothOrders()throws Exception{
        var c=submitted();var r=reviewer("MODERATOR");authorize(c);data(r.send("POST",task(c)+"/claim",claimBody(),key(),true),200);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        doAnswer(inv->{entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return db.queryForObject("SELECT reason FROM review_appeals WHERE id=?",String.class,c.id());}).when(tasks).reason(c.id());
        try{
            var read=pool.submit(()->r.send("GET",task(c),null,null,false));assertTrue(entered.await(10,TimeUnit.SECONDS));
            var revoke=pool.submit(()->c.f().b().send("POST",own(c),grant(1,false),key(),true));
            Thread.sleep(250);assertFalse(revoke.isDone());release.countDown();data(read.get(20,TimeUnit.SECONDS),200);data(revoke.get(20,TimeUnit.SECONDS),200);
        }finally{release.countDown();pool.shutdownNow();reset(tasks);}
        assertEquals(404,r.send("GET",task(c),null,null,false).statusCode());
        data(c.f().b().send("POST",own(c),grant(2,true),key(),true),200);
        // Hold the revoke transaction before its commit; the following read must wait and then deny.
        var revoked=new CountDownLatch(1);var finish=new CountDownLatch(1);var next=Executors.newFixedThreadPool(2);
        doAnswer(inv->{db.update("INSERT INTO review_appeal_access_audit(appeal_id,actor_id,action,recorded_at) VALUES(?,?,?,?)",inv.getArgument(0),inv.getArgument(1),inv.getArgument(2),java.sql.Timestamp.from(inv.getArgument(3)));revoked.countDown();assertTrue(finish.await(10,TimeUnit.SECONDS));return null;}).when(tasks).audit(eq(c.id()),anyLong(),eq("REVOKE"),any(Instant.class));
        try{
            var revoke=next.submit(()->c.f().b().send("POST",own(c),grant(3,false),key(),true));assertTrue(revoked.await(10,TimeUnit.SECONDS));
            var read=next.submit(()->r.send("GET",task(c),null,null,false));Thread.sleep(250);assertFalse(read.isDone());finish.countDown();data(revoke.get(20,TimeUnit.SECONDS),200);assertEquals(404,read.get(20,TimeUnit.SECONDS).statusCode());
        }finally{finish.countDown();next.shutdownNow();reset(tasks);}
    }
    @Test void migrationConstraintsAndOpenApiAreExplicit()throws Exception{
        var c=submitted();authorize(c);var r=reviewer("ADMIN");data(r.send("POST",task(c)+"/claim",claimBody(),key(),true),200);
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO review_appeal_assignments(appeal_id,reviewer_id,claimed_at) VALUES(?,?,UTC_TIMESTAMP(6))",c.id(),r.user));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE review_appeal_authorizations SET version=0 WHERE appeal_id=?",c.id()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("DELETE FROM review_appeals WHERE id=?",c.id()));
        var response=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());
        var spec=json.readTree(response.body());assertEquals(Set.of("id","submittedAt","state"),fields(spec.get("components").get("schemas").get("ReviewAppealTask").get("properties")));
        assertFalse(spec.get("paths").get("/api/v1/admin/review-appeal-tasks/{id}").has("delete"));
    }
}
