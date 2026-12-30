package com.competitionpartner;

import com.competitionpartner.modules.notification.mapper.NotificationMapper;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.resume.mapper.EvidenceDecisionMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000","app.test.evidence-notifications=true"})
class EvidenceNotificationApiIT extends EvidenceReviewTestSupport {
    @MockitoSpyBean NotificationMapper notifications;
    @MockitoSpyBean EvidenceDecisionMapper decisions;
    @Autowired NotificationService publisher;
    @AfterEach void resetNotificationSpies() { reset(notifications, decisions); }

    String task(String r) { return "/admin/evidence-review-tasks/"+r; }
    Client reviewer() throws Exception {
        var a=account();db.update("INSERT INTO user_roles VALUES(?,'MODERATOR')",a.user);
        data(a.send("POST","/auth/login",Map.of("email",a.email,"password",password),null,true),200);a.token();return a;
    }
    String request(Client o,String id) throws Exception {
        return submit(o,id,1,null,List.of(file(o,id,1,null)),key()).get("requestId").asText();
    }
    void claim(Client a,String r) throws Exception {
        data(a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),key(),true),200);
    }
    Map<String,Object> decision(String status) { return Map.of("expectedRequestVersion",2,"decision",status,"note","合成私有审核说明，不应复制到通知"); }
    JsonNode decide(Client a,String r,String status,String k) throws Exception { return data(a.send("POST",task(r)+"/decision",decision(status),k,true),200); }
    int count(String r) { return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE evidence_review_id=?",Integer.class,r); }
    String target(String id,String r) { return "/account/experiences/"+id+"/revisions/1/evidence-reviews/"+r; }
    JsonNode page(Client c) throws Exception { return data(c.send("GET","/notifications",null,null,false),200); }

    private String notifyOwner(Client owner,Client agent) throws Exception {
        String r=request(owner,createId(owner));
        claim(agent,r);
        decide(agent,r,"APPROVED",key());
        return page(owner).get("items").get(0).get("id").asText();
    }

    @Test void unreadPagingAndConfirmedBoundaryRespectAccountNewerMessagesAndConcurrentRetries() throws Exception {
        var owner=account();
        var other=account();
        var agent=reviewer();
        var oldest=notifyOwner(owner,agent);
        var foreign=notifyOwner(other,agent);
        var limit=notifyOwner(owner,agent);
        var later=notifyOwner(owner,agent);
        String endpoint="/notifications/"+limit+"/read-through";
        String unread="/notifications?unreadOnly=true&size=1";
        assertEquals(limit,data(owner.send("GET",unread+"&page=2",null,null,false),200).get("items").get(0).get("id").asText());
        assertEquals(403,owner.send("PUT",endpoint,null,null,false).statusCode());
        assertEquals(404,other.send("PUT",endpoint,null,null,true).statusCode());
        assertEquals(404,owner.send("PUT","/notifications/"+foreign+"/read-through",null,null,true).statusCode());
        assertEquals(400,owner.send("PUT","/notifications/9999999999999999999/read-through",null,null,true).statusCode());
        assertEquals(400,owner.send("PUT",endpoint+"?userId="+other.user,null,null,true).statusCode());
        assertEquals(400,owner.send("PUT",endpoint,Map.of("recipient",other.user),null,true).statusCode());
        assertEquals(3,page(owner).get("unreadCount").asInt());

        var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> click=()->{
                start.await();
                return data(owner.send("PUT",endpoint,null,null,true),200).asInt();
            };
            var a=pool.submit(click);
            var b=pool.submit(click);
            start.countDown();
            assertEquals(Set.of(0,2),Set.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS)));
        } finally {pool.shutdownNow();}
        var only=data(owner.send("GET",unread,null,null,false),200);
        assertEquals(1,only.get("total").asInt());
        assertEquals(1,only.get("unreadCount").asInt());
        assertEquals(later,only.get("items").get(0).get("id").asText());
        assertEquals(0,data(owner.send("GET",unread+"&page=2",null,null,false),200).get("items").size());
        var all=page(owner);
        assertEquals(3,all.get("total").asInt());
        assertEquals(oldest,all.get("items").get(2).get("id").asText());
        assertFalse(all.get("items").get(2).get("readAt").isNull());
        assertEquals(0,data(owner.send("PUT",endpoint,null,null,true),200).asInt());
        assertEquals(all,page(owner));
        assertEquals(1,page(other).get("unreadCount").asInt());
    }

    @Test void bothOutcomesNotifyOnlyOwnerWithGenericCopyAndExactPrivateVersionRoute() throws Exception {
        for(String status:List.of("APPROVED","REJECTED")) {
            var o=account();var a=reviewer();String id=createId(o),r=request(o,id);claim(a,r);
            assertEquals(0,page(o).get("total").asInt());decide(a,r,status,key());
            var p=page(o);assertEquals(1,p.get("total").asInt());assertEquals(1,p.get("unreadCount").asInt());
            var n=p.get("items").get(0);assertEquals("EVIDENCE_REVIEW_DECIDED",n.get("kind").asText());
            assertEquals("材料审核结果已更新",n.get("title").asText());assertEquals(target(id,r),n.get("targetPath").asText());
            assertTrue(n.get("body").asText().contains("不代表主办方确认"));assertTrue(n.get("readAt").isNull());
            assertFalse(n.toString().contains("合成私有审核说明"));assertFalse(n.toString().contains("合成自述"));assertFalse(n.has("reviewerId"));
            assertEquals(0,page(a).get("total").asInt());assertEquals(1,count(r));
            assertEquals(status,detail(o,id,1,r).get("conclusion").get("decision").asText());
            assertEquals(404,a.send("GET",task(r),null,null,false).statusCode());
        }
    }

    @Test void deliveryFailureRollsBackConclusionAuditCommandAndTaskClosure() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id),k=key();claim(a,r);
        doThrow(new IllegalStateException("synthetic notification failure")).when(notifications).insertEvidenceDecision(anyLong(),anyString(),anyString(),anyString());
        assertEquals(500,a.send("POST",task(r)+"/decision",decision("APPROVED"),k,true).statusCode());reset(notifications);
        assertPending(o,id,r);assertEquals(200,a.send("GET",task(r),null,null,false).statusCode());
        decide(a,r,"APPROVED",k);assertEquals(1,count(r));assertEquals(404,a.send("GET",task(r),null,null,false).statusCode());
    }

    @Test void commandFailureAfterNotificationInsertRollsBackNotificationToo() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id),k=key();claim(a,r);
        doThrow(new IllegalStateException("synthetic receipt failure")).when(decisions).remember(anyLong(),anyString(),anyString(),any());
        assertEquals(500,a.send("POST",task(r)+"/decision",decision("REJECTED"),k,true).statusCode());reset(decisions);
        assertPending(o,id,r);decide(a,r,"REJECTED",k);assertEquals(1,count(r));
    }

    @Test void sameKeyAndCompetingNewKeysProduceOnlyOneNotificationPerConclusion() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id),k=key();claim(a,r);
        var pool=Executors.newFixedThreadPool(2);try {
            var gate=new CountDownLatch(1);
            var x=pool.submit(()->{gate.await();return decide(a,r,"REJECTED",k);});var y=pool.submit(()->{gate.await();return decide(a,r,"REJECTED",k);});gate.countDown();
            assertEquals(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS));assertEquals(1,count(r));
            String next=request(o,id);claim(a,next);var start=new CountDownLatch(1);
            var p=pool.submit(()->{start.await();return a.send("POST",task(next)+"/decision",decision("APPROVED"),key(),true).statusCode();});
            var q=pool.submit(()->{start.await();return a.send("POST",task(next)+"/decision",decision("REJECTED"),key(),true).statusCode();});start.countDown();
            var codes=new ArrayList<>(List.of(p.get(20,TimeUnit.SECONDS),q.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(1,count(next));
        } finally {pool.shutdownNow();}
    }

    @Test void readIsOwnerOnlyIdempotentAndOldConclusionReplayDoesNotCreateOrResetUnread() throws Exception {
        var o=account();var a=reviewer();var other=account();String id=createId(o),r=request(o,id),k=key();claim(a,r);var receipt=decide(a,r,"APPROVED",k);
        String n=page(o).get("items").get(0).get("id").asText();
        assertEquals(404,other.send("PUT","/notifications/"+n+"/read",null,null,true).statusCode());
        assertEquals(404,a.send("PUT","/notifications/"+n+"/read",null,null,true).statusCode());
        assertEquals(403,o.send("PUT","/notifications/"+n+"/read",null,null,false).statusCode());
        var first=data(o.send("PUT","/notifications/"+n+"/read",null,null,true),200);
        assertEquals(first,data(o.send("PUT","/notifications/"+n+"/read",null,null,true),200));
        assertEquals(receipt,decide(a,r,"APPROVED",k));assertEquals(1,count(r));assertEquals(0,page(o).get("unreadCount").asInt());
        assertEquals(first.get("readAt"),page(o).get("items").get(0).get("readAt"));
        assertEquals(404,other.send("GET",root(id,1)+"/"+r,null,null,false).statusCode());
    }

    @Test void withdrawalRaceNotifiesOnlyWhenConclusionWinsAndWithdrawnTaskNeverNotifies() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id);claim(a,r);
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);try {
            var d=pool.submit(()->{start.await();return a.send("POST",task(r)+"/decision",decision("APPROVED"),key(),true).statusCode();});
            var w=pool.submit(()->{start.await();return o.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",2),key(),true).statusCode();});start.countDown();
            int dc=d.get(20,TimeUnit.SECONDS),wc=w.get(20,TimeUnit.SECONDS);var codes=new ArrayList<>(List.of(dc,wc));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(dc==200?1:0,count(r));
        } finally {pool.shutdownNow();}
        String secondId=createId(o),second=request(o,secondId);claim(a,second);
        data(o.send("POST",root(secondId,1)+"/"+second+"/withdraw",Map.of("expectedRequestVersion",2),key(),true),200);
        assertEquals(409,a.send("POST",task(second)+"/decision",decision("REJECTED"),key(),true).statusCode());assertEquals(0,count(second));
    }

    @Test void databaseRejectsWrongRecipientUnclosedReferenceDuplicateAndMixedContext() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id);claim(a,r);decide(a,r,"APPROVED",key());
        sqlError(1452,()->db.update("UPDATE notifications SET recipient_id=? WHERE evidence_review_id=?",a.user,r));
        assertEquals(o.user,db.queryForObject("SELECT recipient_id FROM notifications WHERE evidence_review_id=?",Long.class,r));
        sqlError(1062,()->notifications.insertEvidenceDecision(o.user,key(),r,target(id,r)));
        String nextId=createId(o),pending=request(o,nextId);
        sqlError(1452,()->notifications.insertEvidenceDecision(o.user,key(),pending,target(nextId,pending)));
        sqlError(3819,()->db.update("UPDATE notifications SET kind='LEAD_RESULT' WHERE evidence_review_id=?",r));
        sqlError(3819,()->db.update("UPDATE notifications SET scope_id=1 WHERE evidence_review_id=?",r));
        assertEquals(1,count(r));assertEquals(1,page(o).get("total").asInt());
    }

    @Test void preExistingConclusionReplayDoesNotBackfillAndPublishingRequiresBusinessTransaction() throws Exception {
        var o=account();var a=reviewer();String id=createId(o),r=request(o,id),k=key();claim(a,r);var receipt=decide(a,r,"REJECTED",k);
        db.update("DELETE FROM notifications WHERE evidence_review_id=?",r); // Simulate a result predating V56.
        assertEquals(receipt,decide(a,r,"REJECTED",k));assertEquals(0,count(r));
        assertThrows(IllegalTransactionStateException.class,()->publisher.publishEvidenceDecision(o.user,id,1,r));assertEquals(0,count(r));
    }

    void assertPending(Client o,String id,String r) throws Exception {
        var d=detail(o,id,1,r);assertEquals("PENDING",d.get("request").get("status").asText());assertEquals(2,d.get("request").get("requestVersion").asInt());assertTrue(d.get("conclusion").isNull());assertEquals(0,count(r));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM evidence_review_decisions WHERE request_id=?",Integer.class,r));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM evidence_decision_commands WHERE request_id=?",Integer.class,r));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM evidence_review_access_audit WHERE request_id=? AND action='DECIDE'",Integer.class,r));
    }
    void sqlError(int code,Runnable operation) {
        var error=assertThrows(DataAccessException.class,operation::run);
        var sql=assertInstanceOf(java.sql.SQLException.class,error.getMostSpecificCause());
        if(code==1452){
            // MySQL may hide constraint details from the restricted runtime account (1216).
            assertEquals("23000",sql.getSQLState());assertTrue(Set.of(1216,1452).contains(sql.getErrorCode()));
        }else assertEquals(code,sql.getErrorCode());
    }
}
