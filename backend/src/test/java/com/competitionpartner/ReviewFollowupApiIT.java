package com.competitionpartner;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.sql.Timestamp;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;

@GovernanceIntegration
class ReviewFollowupApiIT extends ReviewAppealAccessTestSupport {
    String token(){return UUID.randomUUID().toString();}
    String mine(Case c){return "/me/review-followups/"+c.id();}
    String queue="/admin/review-rechecks";
    Map<String,Object> note(String text){return Map.of("statement",text,"authorized",true,"confirmed",true);}
    Map<String,Object> grantNote(long v,boolean enabled){return Map.of("expectedVersion",v,"authorized",enabled,"confirmed",true);}
    Map<String,Object> verdict(long v){return Map.of("expectedVersion",v,"outcome","KEEP_RULES","explanation","复核后按现有规则展示","confirmed",true);}
    @AfterEach void cleanupFollowup(){
        for(long user:users)db.update("DELETE FROM notifications WHERE recipient_id=? AND kind='REVIEW_RECHECK_DECIDED'",user);
        for(var s:sources)for(String table:List.of("review_followup_audit","review_appeal_supplements","review_reconsiderations"))
            db.update("DELETE t FROM "+table+" t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=?",s.team());
    }
    Client assigned(Case c)throws Exception{
        authorize(c);var reviewer=reviewer("MODERATOR");
        data(reviewer.send("POST",task(c)+"/claim",claimBody(),key(),true),200);
        return reviewer;
    }
    @Test void onlyAuthorizedSupplementAndCurrentOriginalAssignmentCanRead()throws Exception{
        var c=submitted();var owner=c.f().b();var other=reviewer("ADMIN");
        var path=mine(c)+"/notes";var task=task(c)+"/notes";var key=token();
        assertEquals(409,owner.send("POST",path,note("补充一"),key,true).statusCode());
        var a=assigned(c);
        assertEquals(404,c.f().a().send("GET",mine(c),null,null,false).statusCode());
        assertEquals(403,owner.send("POST",path,note("补充一"),key,false).statusCode());
        for(int i=0;i<2;i++)assertEquals(204,owner.send("POST",path,note("补充一"),key,true).statusCode());
        assertEquals(409,owner.send("POST",path,note("补充二"),key,true).statusCode());
        var notes=data(owner.send("GET",mine(c),null,null,false),200).get("notes");
        assertEquals(1,notes.size());
        assertEquals(404,other.send("GET",task,null,null,false).statusCode());
        assertEquals("补充一",data(a.send("GET",task,null,null,false),200).at("/0/text").asText());
        String item=path+"/"+notes.get(0).get("id").asText();
        assertEquals(204,owner.send("PUT",item,grantNote(1,false),token(),true).statusCode());
        assertTrue(data(a.send("GET",task,null,null,false),200).isEmpty());
        data(owner.send("POST",own(c),grant(1,false),key(),true),200);
        assertEquals(404,a.send("GET",task,null,null,false).statusCode());
        assertEquals(409,owner.send("PUT",item,grantNote(2,true),token(),true).statusCode());
    }
    @Test void secondReviewRequiresAnotherReviewerAndActivePermissionAndPreservesHistory()throws Exception{
        var c=submitted();var owner=c.f().b();var old=assigned(c);var next=reviewer("ADMIN");var rival=reviewer("MODERATOR");
        String path=mine(c)+"/recheck",detail=queue+"/"+c.id(),claim=detail+"/claim",decision=detail+"/decision";
        String received=root(c).replace("/appeal","");
        var ask=note("授权复核方阅读此段合成复核说明");
        assertEquals(409,owner.send("POST",path,ask,token(),true).statusCode());
        data(old.send("POST",task(c)+"/decision",Map.of("policyVersion","REVIEW_APPEAL_DECISION_V1",
            "outcome","HIDE_RECEIVED","explanation","合成初次决定","confirmed",true),key(),true),200);
        assertEquals(404,owner.send("GET",received,null,null,false).statusCode());
        assertEquals(204,owner.send("POST",path,ask,token(),true).statusCode());
        assertEquals(409,owner.send("POST",path,ask,token(),true).statusCode());
        assertEquals(404,old.send("POST",claim,Map.of("confirmed",true),token(),true).statusCode());
        assertTrue(data(old.send("GET",queue,null,null,false),200).isEmpty());
        var tasks=data(next.send("GET",queue,null,null,false),200);
        assertEquals(3,tasks.get(0).size());assertFalse(tasks.toString().contains("说明"));
        assertEquals(404,next.send("GET",detail,null,null,false).statusCode());
        var pool=Executors.newFixedThreadPool(2);
        Client assigned;
        try{
            var a=pool.submit(()->next.send("POST",claim,Map.of("confirmed",true),token(),true).statusCode());
            var b=pool.submit(()->rival.send("POST",claim,Map.of("confirmed",true),token(),true).statusCode());
            var codes=new ArrayList<>(List.of(a.get(12,TimeUnit.SECONDS),b.get(12,TimeUnit.SECONDS)));
            assigned=codes.get(0)==204?next:rival;
            Collections.sort(codes);assertEquals(List.of(204,404),codes);
        }finally{pool.shutdownNow();}
        var loaded=data(assigned.send("GET",detail,null,null,false),200);
        assertEquals(5,loaded.get("scores").size());assertEquals(ask.get("statement"),loaded.get("statement").asText());
        assertFalse(loaded.toString().matches(".*(私有事实说明|私有申诉理由|authorId|ownerId).*"));
        assertEquals(204,owner.send("PUT",path,grantNote(2,false),token(),true).statusCode());
        assertEquals(404,assigned.send("GET",detail,null,null,false).statusCode());
        assertEquals(404,assigned.send("POST",decision,verdict(2),token(),true).statusCode());
        assertEquals(204,owner.send("PUT",path,grantNote(3,true),token(),true).statusCode());
        assertEquals(409,assigned.send("POST",decision,verdict(2),token(),true).statusCode());
        var k=token();
        for(int i=0;i<2;i++)assertEquals(204,assigned.send("POST",decision,verdict(4),k,true).statusCode());
        assertEquals(404,assigned.send("GET",detail,null,null,false).statusCode());
        assertEquals(409,owner.send("PUT",path,grantNote(5,false),token(),true).statusCode());
        assertEquals(200,owner.send("GET",received,null,null,false).statusCode());
        assertEquals("KEEP_RULES",data(owner.send("GET",root(c)+"/decision",null,null,false),200).get("outcome").asText());
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_key=CONCAT('review-recheck:',?) AND kind='REVIEW_RECHECK_DECIDED'",Integer.class,c.id()));
        assertEquals("HIDE_RECEIVED",db.queryForObject("SELECT outcome FROM review_appeal_decisions WHERE appeal_id=?",String.class,c.id()));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM review_followup_audit WHERE appeal_id=? AND action='DECIDE'",Integer.class,c.id()));
    }
}
