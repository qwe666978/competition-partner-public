package com.competitionpartner;

import com.competitionpartner.modules.resume.mapper.EvidenceAccessMapper;
import com.competitionpartner.modules.resume.mapper.EvidenceDecisionMapper;
import com.competitionpartner.modules.resume.service.EvidenceTaskAuthorization;
import com.competitionpartner.modules.resume.service.PrivateEvidenceStore;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000","app.test.evidence-decisions=true"})
class EvidenceDecisionApiIT extends EvidenceReviewTestSupport {
    @MockitoSpyBean EvidenceDecisionMapper decisions;
    @MockitoSpyBean EvidenceAccessMapper access;
    @MockitoSpyBean EvidenceTaskAuthorization authorization;
    @MockitoSpyBean PrivateEvidenceStore storage;

    @AfterEach void resetDecisionSpies() { reset(decisions,access,authorizationTarget(),storage); }
    EvidenceTaskAuthorization authorizationTarget() { return AopTestUtils.getUltimateTargetObject(authorization); }
    String task(String r) { return "/admin/evidence-review-tasks/"+r; }
    String endpoint(String r) { return task(r)+"/decision"; }
    Client reviewer() throws Exception {
        var c=account(); db.update("INSERT INTO user_roles VALUES(?,'MODERATOR')",c.user);
        data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200); c.token(); return c;
    }
    Map<String,Object> decision(String value,long version) { return Map.of("expectedRequestVersion",version,"decision",value,"note","合成说明：仅核对指定版及本次材料，不代表官方认证"); }
    String request(Client o,String id,String f) throws Exception { return submit(o,id,1,null,List.of(f),key()).get("requestId").asText(); }
    void claim(Client a,String r) throws Exception { data(a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),key(),true),200); }
    JsonNode decide(Client a,String r,String value,String k) throws Exception { return data(a.send("POST",endpoint(r),decision(value,2),k,true),200); }
    int decisionCount(String r) { return db.queryForObject("SELECT COUNT(*) FROM evidence_review_decisions WHERE request_id=?",Integer.class,r); }
    int auditCount(String r) { return db.queryForObject("SELECT COUNT(*) FROM evidence_review_access_audit WHERE request_id=? AND action='DECIDE'",Integer.class,r); }

    String materialStatus(Client owner,String id) throws Exception {
        var rows=data(owner.send("GET","/me/experiences/statuses?id="+id,null,null,false),200);
        return rows.get(0).get("materialReview").asText();
    }

    @Test void approvalIsPrivateVersionBoundAndImmediatelyClosesTaskAccess() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),f=file(o,id,1,null),r=request(o,id,f);claim(a,r);
        assertEquals("PENDING",materialStatus(o,id));
        var receipt=decide(a,r,"APPROVED",key());assertEquals(3,receipt.get("requestVersion").asInt());
        assertEquals("APPROVED",materialStatus(o,id));
        var d=detail(o,id,1,r);assertEquals("APPROVED",d.get("request").get("status").asText());
        var conclusion=d.get("conclusion");assertEquals(Set.of("decision","note","sourceType","reviewedAt"),fields(conclusion));
        assertEquals("MATERIAL_REVIEW",conclusion.get("sourceType").asText());assertEquals(1,d.get("files").size());assertFalse(d.toString().contains("reviewerId"));
        assertEquals(404,a.send("GET",task(r),null,null,false).statusCode());
        assertEquals(404,a.send("GET",task(r)+"/files/"+f+"/download",null,null,false).statusCode());
        assertFalse(data(a.send("GET","/admin/evidence-review-tasks?scope=MINE",null,null,false),200).toString().contains(r));
        var current=data(o.send("GET","/me/experiences/"+id,null,null,false),200);
        assertEquals("PRIVATE",current.get("visibility").asText());assertEquals("USER_CLAIM",current.get("sourceType").asText());assertEquals(1,current.get("version").asInt());
        assertEquals(409,o.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",3),key(),true).statusCode());
        assertEquals(1,decisionCount(r));assertEquals(1,auditCount(r));
    }

    @Test void rejectedRequestCanBeExplicitlyResubmittedWithoutChangingOldConclusion() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),f=file(o,id,1,null),r=request(o,id,f);claim(a,r);decide(a,r,"REJECTED",key());
        var original=detail(o,id,1,r);String replacement=file(o,id,1,null);
        String next=request(o,id,replacement);assertNotEquals(r,next);
        assertEquals(List.of(replacement),toIds(detail(o,id,1,next).get("files")));
        assertTrue(detail(o,id,1,next).get("conclusion").isNull());assertEquals(original,detail(o,id,1,r));
        assertEquals(404,a.send("GET",task(next),null,null,false).statusCode());
        var noConsent=body(null,List.of(replacement));noConsent.put("consentAccepted",false);
        assertEquals(400,o.send("POST",root(id,1),noConsent,key(),true).statusCode());
    }

    @Test void approvedTargetBlocksResubmissionButNeverApprovesANewContentVersion() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),f=file(o,id,1,null),r=request(o,id,f);claim(a,r);decide(a,r,"APPROVED",key());
        var blocked=o.send("POST",root(id,1),body(null,List.of(f)),key(),true);assertEquals(409,blocked.statusCode());assertTrue(blocked.body().contains("EVIDENCE_REVIEW_APPROVED"));
        var before=detail(o,id,1,r);data(patch(o,id,1,"合成修订，不能继承旧核验",key()),200);
        assertEquals("NONE",materialStatus(o,id));
        assertEquals(0,data(o.send("GET",root(id,2),null,null,false),200).get("total").asInt());
        String next=submit(o,id,2,null,List.of(file(o,id,2,null)),key()).get("requestId").asText();
        assertTrue(detail(o,id,2,next).get("conclusion").isNull());assertEquals(before,detail(o,id,1,r));
        assertEquals("USER_CLAIM",data(o.send("GET","/me/experiences/"+id,null,null,false),200).get("sourceType").asText());
    }

    @Test void awardDecisionIsOnlyForOneAwardAndDoesNotCoverTheWholeExperience() throws Exception {
        var o=account();var a=reviewer();String id=createId(o);
        String award=data(o.send("POST","/me/experiences/"+id+"/awards",Map.of("expectedVersion",1,"name","合成奖项","levelText",""),key(),true),200).get("awards").get(0).get("awardId").asText();
        String f=file(o,id,2,award),r=submit(o,id,2,award,List.of(f),key()).get("requestId").asText();claim(a,r);decide(a,r,"APPROVED",key());
        assertEquals(award,detail(o,id,2,r).get("request").get("awardId").asText());
        assertEquals("NONE",materialStatus(o,id));
        assertEquals(409,o.send("POST",root(id,2),body(award,List.of(f)),key(),true).statusCode());
        String whole=submit(o,id,2,null,List.of(file(o,id,2,null)),key()).get("requestId").asText();assertTrue(detail(o,id,2,whole).get("conclusion").isNull());
        assertEquals("USER_CLAIM",data(o.send("GET","/me/experiences/"+id+"/revisions/2/awards",null,null,false),200).get("awards").get(0).get("sourceType").asText());
    }

    @Test void onlyAssignedActiveReviewerWithCsrfCanDecideAndOwnerAloneCanReadConclusion() throws Exception {
        var o=account();var a=reviewer();var b=reviewer();String id=createId(o),r=request(o,id,file(o,id,1,null));
        assertEquals(404,a.send("POST",endpoint(r),decision("APPROVED",1),key(),true).statusCode());claim(a,r);
        assertEquals(404,b.send("POST",endpoint(r),decision("APPROVED",2),key(),true).statusCode());
        assertEquals(403,o.send("POST",endpoint(r),decision("APPROVED",2),key(),true).statusCode());
        assertEquals(403,a.send("POST",endpoint(r),decision("APPROVED",2),key(),false).statusCode());
        var guest=new Client();guest.token();assertEquals(401,guest.send("POST",endpoint(r),decision("APPROVED",2),key(),true).statusCode());
        decide(a,r,"APPROVED",key());assertEquals(404,b.send("GET",root(id,1)+"/"+r,null,null,false).statusCode());
        db.update("DELETE FROM user_roles WHERE user_id=? AND role='MODERATOR'",a.user);
        assertEquals(401,a.send("POST",endpoint(r),decision("APPROVED",2),key(),true).statusCode());
    }

    @Test void inactiveOwnerBlocksDecisionAndSelfReviewCannotBypassAssignment() throws Exception {
        var o=reviewer();var a=reviewer();String id=createId(o),r=request(o,id,file(o,id,1,null));
        assertEquals(404,o.send("POST",endpoint(r),decision("APPROVED",1),key(),true).statusCode());claim(a,r);
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",o.user);
        assertEquals(404,a.send("POST",endpoint(r),decision("APPROVED",2),key(),true).statusCode());assertEquals(0,decisionCount(r));
    }

    @Test void strictBodyQueryStateAndKeyValidationNeverCreatesAConclusion() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id,file(o,id,1,null));claim(a,r);
        for(Object version:List.of("2",2.0,0,9007199254740991L)) {
            assertEquals(400,a.send("POST",endpoint(r),Map.of("expectedRequestVersion",version,"decision","APPROVED","note","说明"),key(),true).statusCode());
        }
        for(Object note:List.of(" ","字".repeat(1001),123))assertEquals(400,a.send("POST",endpoint(r),Map.of("expectedRequestVersion",2,"decision","REJECTED","note",note),key(),true).statusCode());
        var forged=new HashMap<>(decision("APPROVED",2));forged.put("reviewerId",a.user);assertEquals(400,a.send("POST",endpoint(r),forged,key(),true).statusCode());
        assertEquals(400,a.send("POST",endpoint(r)+"?owner=1",decision("APPROVED",2),key(),true).statusCode());
        assertEquals(400,a.send("POST",endpoint(r),decision("PENDING",2),key(),true).statusCode());
        assertEquals(400,a.send("POST",endpoint(r),decision("APPROVED",2),null,true).statusCode());
        assertEquals(409,a.send("POST",endpoint(r),decision("APPROVED",1),key(),true).statusCode());assertEquals(0,decisionCount(r));
    }

    @Test void originalDecisionReceiptReplaysExactlyWithoutReopeningOrDuplicatingAudit() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),f=file(o,id,1,null),r=request(o,id,f),k=key(),claimKey=key();
        data(a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),claimKey,true),200);
        var receipt=decide(a,r,"REJECTED",k);assertEquals(receipt,decide(a,r,"REJECTED",k));
        var altered=new HashMap<>(decision("REJECTED",2));altered.put("note","不同说明");
        assertEquals(409,a.send("POST",endpoint(r),altered,k,true).statusCode());assertEquals(409,a.send("POST",endpoint(r),decision("APPROVED",2),key(),true).statusCode());
        assertEquals(404,a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),claimKey,true).statusCode());
        assertEquals(404,a.send("GET",task(r)+"/files/"+f+"/download",null,null,false).statusCode());
        String next=request(o,id,f);claim(a,next);assertEquals(409,a.send("POST",endpoint(next),decision("REJECTED",2),k,true).statusCode());
        assertEquals(receipt,decide(a,r,"REJECTED",k));assertEquals(1,decisionCount(r));assertEquals(1,auditCount(r));
    }

    @Test void auditOrCommandFailureRollsBackStatusConclusionAndReceipt() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id,file(o,id,1,null)),k=key();claim(a,r);
        doThrow(new IllegalStateException("synthetic audit failure")).when(access).audit(eq(r),eq(a.user),eq("DECIDE"),isNull(),any());
        assertEquals(500,a.send("POST",endpoint(r),decision("APPROVED",2),k,true).statusCode());reset(access);assertPending(o,id,r);
        doThrow(new IllegalStateException("synthetic command failure")).when(decisions).remember(anyLong(),anyString(),anyString(),any());
        assertEquals(500,a.send("POST",endpoint(r),decision("APPROVED",2),k,true).statusCode());reset(decisions);assertPending(o,id,r);
        decide(a,r,"APPROVED",k);assertEquals(1,decisionCount(r));assertEquals(1,auditCount(r));
    }

    @Test void concurrentSameKeyReturnsOneReceiptWhileDifferentKeysHaveOneWinner() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id,file(o,id,1,null)),k=key();claim(a,r);
        var pool=Executors.newFixedThreadPool(2);try {
            var start=new CountDownLatch(1);var x=pool.submit(()->{start.await();return decide(a,r,"REJECTED",k);});var y=pool.submit(()->{start.await();return decide(a,r,"REJECTED",k);});start.countDown();
            assertEquals(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS));assertEquals(1,decisionCount(r));assertEquals(1,auditCount(r));
            String next=request(o,id,file(o,id,1,null));claim(a,next);var gate=new CountDownLatch(1);
            var p=pool.submit(()->{gate.await();return a.send("POST",endpoint(next),decision("APPROVED",2),key(),true).statusCode();});
            var q=pool.submit(()->{gate.await();return a.send("POST",endpoint(next),decision("REJECTED",2),key(),true).statusCode();});gate.countDown();
            var statuses=new ArrayList<>(List.of(p.get(20,TimeUnit.SECONDS),q.get(20,TimeUnit.SECONDS)));Collections.sort(statuses);assertEquals(List.of(200,409),statuses);assertEquals(1,decisionCount(next));assertEquals(1,auditCount(next));
        } finally {pool.shutdownNow();}
    }

    @Test void decisionAndOwnerWithdrawalAreMutuallyExclusiveRealHttpCommands() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id,file(o,id,1,null));claim(a,r);
        var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);try {
            var d=pool.submit(()->{gate.await();return a.send("POST",endpoint(r),decision("APPROVED",2),key(),true).statusCode();});
            var w=pool.submit(()->{gate.await();return o.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",2),key(),true).statusCode();});gate.countDown();
            int dc=d.get(20,TimeUnit.SECONDS),wc=w.get(20,TimeUnit.SECONDS);var statuses=new ArrayList<>(List.of(dc,wc));Collections.sort(statuses);assertEquals(List.of(200,409),statuses);
            assertEquals(dc==200?"APPROVED":"WITHDRAWN",detail(o,id,1,r).get("request").get("status").asText());assertEquals(dc==200?1:0,decisionCount(r));
        } finally {pool.shutdownNow();}
    }

    @Test void decisionCommitBlocksAWaitingReadAndWaitsForAnAlreadyAuthorizedDownload() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),f=file(o,id,1,null),r=request(o,id,f);claim(a,r);
        var reached=new CountDownLatch(1);var release=new CountDownLatch(1);
        doAnswer(inv->{Object row=inv.callRealMethod();reached.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return row;}).when(authorizationTarget()).lock(a.user,r);
        var pool=Executors.newFixedThreadPool(2);try {
            var decision=pool.submit(()->decide(a,r,"REJECTED",key()));assertTrue(reached.await(10,TimeUnit.SECONDS));
            var read=pool.submit(()->a.send("GET",task(r),null,null,false).statusCode());Thread.sleep(150);assertFalse(read.isDone());release.countDown();decision.get(20,TimeUnit.SECONDS);assertEquals(404,read.get(20,TimeUnit.SECONDS));reset(authorizationTarget());
            String next=request(o,id,f);claim(a,next);var bytesReached=new CountDownLatch(1);var bytesRelease=new CountDownLatch(1);
            doAnswer(inv->{bytesReached.countDown();assertTrue(bytesRelease.await(10,TimeUnit.SECONDS));return inv.callRealMethod();}).when(storage).read(eq(f),anyLong(),anyString());
            try {
                var download=pool.submit(()->a.send("GET",task(next)+"/files/"+f+"/download",null,null,false).statusCode());assertTrue(bytesReached.await(10,TimeUnit.SECONDS));
                var closing=pool.submit(()->decide(a,next,"APPROVED",key()));Thread.sleep(150);assertFalse(closing.isDone());bytesRelease.countDown();assertEquals(200,download.get(20,TimeUnit.SECONDS));closing.get(20,TimeUnit.SECONDS);
                assertEquals(404,a.send("GET",task(next),null,null,false).statusCode());
            } finally {bytesRelease.countDown();}
        } finally {release.countDown();pool.shutdownNow();}
    }

    @Test void databaseConstraintsProtectApprovalReservationAndDecisionBinding() throws Exception {
        var o=account();var a=reviewer();var b=reviewer();String id=createId(o),r=request(o,id,file(o,id,1,null));claim(a,r);decide(a,r,"APPROVED",key());
        assertThrows(DataIntegrityViolationException.class,()->db.update("INSERT INTO evidence_review_requests(id,experience_id,revision_no,owner_id,policy_version,consented_at) VALUES(?,?,1,?,'EVIDENCE_REVIEW_V1',UTC_TIMESTAMP(6))",key(),id,o.user));
        assertThrows(DataIntegrityViolationException.class,()->db.update("UPDATE evidence_review_decisions SET reviewer_id=? WHERE request_id=?",b.user,r));
        assertThrows(DataIntegrityViolationException.class,()->db.update("UPDATE evidence_review_decisions SET decision='REJECTED' WHERE request_id=?",r));
        var error=assertThrows(DataAccessException.class,()->db.update("UPDATE evidence_review_decisions SET source_type='ORGANIZER_CONFIRM' WHERE request_id=?",r));
        var sql=assertInstanceOf(java.sql.SQLException.class,error.getMostSpecificCause());assertEquals(3819,sql.getErrorCode());
        assertEquals("APPROVED",detail(o,id,1,r).get("conclusion").get("decision").asText());
    }

    @Test void oldSubmissionReceiptCannotReopenAnApprovedRequestOrReauthorizeFiles() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),f=file(o,id,1,null),k=key();
        var original=submit(o,id,1,null,List.of(f),k);String r=original.get("requestId").asText();claim(a,r);decide(a,r,"APPROVED",key());
        assertEquals(original,submit(o,id,1,null,List.of(f),k));assertEquals("PENDING",original.get("status").asText());
        assertEquals("APPROVED",detail(o,id,1,r).get("request").get("status").asText());
        assertEquals(1,decisionCount(r));assertEquals(1,auditCount(r));assertEquals(404,a.send("GET",task(r)+"/files/"+f+"/download",null,null,false).statusCode());
    }

    void assertPending(Client o,String id,String r) throws Exception {
        var d=detail(o,id,1,r);assertEquals("PENDING",d.get("request").get("status").asText());assertEquals(2,d.get("request").get("requestVersion").asInt());assertTrue(d.get("conclusion").isNull());assertEquals(0,decisionCount(r));assertEquals(0,auditCount(r));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM evidence_decision_commands WHERE request_id=?",Integer.class,r));
    }
    Set<String> fields(JsonNode node) { return node.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()); }
    List<String> toIds(JsonNode node) { var ids=new ArrayList<String>();node.forEach(n->ids.add(n.get("fileId").asText()));return ids; }
}
