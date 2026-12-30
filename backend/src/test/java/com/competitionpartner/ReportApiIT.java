package com.competitionpartner;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.sql.Timestamp;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;

@GovernanceIntegration
class ReportApiIT extends ReviewAppealAccessTestSupport {
    static final String MINE="/me/reports",WORK="/admin/reports",ADMIN="/admin/overview";
    String token(){return UUID.randomUUID().toString();}
    Map<String,Object> report(String kind,Object value){
        return Map.of("kind",kind,"reference",value.toString(),"reason","仅限指定审核员的合成举报","confirmed",true);
    }
    Map<String,Object> agree(){return Map.of("confirmed",true);}
    @AfterEach void clearReports(){
        for(long user:users){
            db.update("DELETE e FROM report_events e JOIN reports r ON r.id=e.report_id WHERE r.reporter_id=?",user);
            db.update("DELETE FROM reports WHERE reporter_id=?",user);
        }
    }
    String submit(Client c,Object body,String key)throws Exception{
        return data(c.send("POST",MINE,body,key,true),201).get("id").asText();
    }
    @Test void onlyOwnerCanConsultHistoryAndReportDoesNotChangeTarget()throws Exception{
        var a=account();var b=account();String key=token();
        assertEquals(401,new Client().send("GET",MINE,null,null,false).statusCode());
        assertEquals(403,a.send("POST",MINE,report("USER",b.user),key,false).statusCode());
        assertEquals(400,a.send("POST",MINE,report("USER",a.user),key,true).statusCode());
        assertEquals(400,a.send("POST",MINE,report("REVIEW",b.user),key,true).statusCode());
        assertEquals(400,a.send("POST",MINE,report("PUBLIC_RESUME",b.user),key,true).statusCode());
        var body=new HashMap<>(report("USER",b.user));
        body.put("confirmed","true");
        assertEquals(400,a.send("POST",MINE,body,key,true).statusCode());
        var id=submit(a,report("USER",b.user),key);
        assertEquals(id,submit(a,report("USER",b.user),key));
        assertEquals(409,a.send("POST",MINE,report("TEAM",b.user),key,true).statusCode());
        assertEquals(1,data(a.send("GET",MINE,null,null,false),200).size());
        assertTrue(data(b.send("GET",MINE,null,null,false),200).isEmpty());
        assertEquals("ACTIVE",db.queryForObject("SELECT status FROM users WHERE id=?",String.class,b.user));
        assertEquals(403,a.send("GET",WORK,null,null,false).statusCode());
        assertEquals(403,b.send("GET",WORK+"/"+id,null,null,false).statusCode());
        assertEquals(403,b.send("GET",ADMIN,null,null,false).statusCode());
    }
    @Test void oneIndependentAssigneeAndImmutableDecision()throws Exception{
        var owner=reviewer("ADMIN");var target=reviewer("MODERATOR");
        var m=reviewer("MODERATOR");var admin=reviewer("ADMIN");
        var id=submit(owner,report("USER",target.user),token());
        String path=WORK+"/"+id;
        for(var related:List.of(owner,target)){
            assertTrue(data(related.send("GET",WORK,null,null,false),200).isEmpty());
            assertEquals(404,related.send("POST",path+"/claim",agree(),token(),true).statusCode());
        }
        assertEquals(403,m.send("GET",ADMIN,null,null,false).statusCode());
        var q=data(m.send("GET",WORK,null,null,false),200);
        assertEquals(4,q.get(0).size());assertFalse(q.toString().contains("合成"));
        assertEquals(404,m.send("GET",path,null,null,false).statusCode());
        var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        Client winner,loser;
        try{
            var left=pool.submit(()->{start.await();return m.send("POST",path+"/claim",agree(),token(),true).statusCode();});
            var right=pool.submit(()->{start.await();return admin.send("POST",path+"/claim",agree(),token(),true).statusCode();});
            start.countDown();
            var first=left.get(15,TimeUnit.SECONDS);var second=right.get(15,TimeUnit.SECONDS);
            assertEquals(List.of(204,404),List.of(first,second).stream().sorted().toList());
            winner=first==204?m:admin;loser=first==204?admin:m;
        }finally{pool.shutdownNow();}
        assertEquals(1,data(winner.send("GET",WORK+"?mine=true",null,null,false),200).size());
        assertEquals(404,loser.send("GET",path,null,null,false).statusCode());
        var detail=data(winner.send("GET",path,null,null,false),200);
        assertEquals(6,detail.size());assertTrue(detail.get("reason").asText().contains("合成"));
        assertTrue(data(admin.send("GET",ADMIN,null,null,false),200).get("openReports").asLong()>0);
        var body=new HashMap<String,Object>(Map.of("outcome","FOLLOW_UP","confirmed",true,"explanation","交由人工后续处理"));
        var command=token();
        assertEquals(404,loser.send("POST",path+"/decision",body,command,true).statusCode());
        for(int i=0;i<2;i++)assertEquals(204,winner.send("POST",path+"/decision",body,command,true).statusCode());
        body.put("outcome","NO_ACTION");
        assertEquals(409,winner.send("POST",path+"/decision",body,command,true).statusCode());
        assertEquals(404,winner.send("GET",path,null,null,false).statusCode());
        assertEquals("FOLLOW_UP",data(owner.send("GET",MINE,null,null,false),200).at("/0/outcome").asText());
        assertEquals(4,db.queryForObject("SELECT COUNT(*) FROM report_events WHERE report_id=?",Integer.class,id));
        var log=data(admin.send("GET",ADMIN+"/events",null,null,false),200);
        assertEquals(3,log.size());assertFalse(log.toString().contains("合成"));assertFalse(log.toString().contains("SUBMIT"));
        assertEquals("ACTIVE",db.queryForObject("SELECT status FROM users WHERE id=?",String.class,target.user));
    }
    @Test void unrelatedTeamAndAppealGuardIsRecheckedBeforeReadAndDecision()throws Exception{
        var f=fixture();var author=account();var independent=reviewer("MODERATOR");
        promote(f.a(),"ADMIN");promote(f.b(),"MODERATOR");
        String path=WORK+"/"+submit(author,report("TEAM",f.source().team()),token());
        var review=new HashMap<>(report("REVIEW",f.a().user));review.put("teamId",Long.toString(f.source().team()));
        submit(author,review,token());
        submit(author,report("COMPETITION",f.source().scope()),token());
        assertTrue(data(f.a().send("GET",WORK,null,null,false),200).isEmpty());
        assertEquals(1,data(f.b().send("GET",WORK,null,null,false),200).size());
        assertEquals(3,data(independent.send("GET",WORK,null,null,false),200).size());
        assertEquals(204,independent.send("POST",path+"/claim",agree(),token(),true).statusCode());
        db.update("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(?,?,?,'MEMBER',CURRENT_TIMESTAMP(6))",
            f.source().team(),f.source().scope(),independent.user);
        assertEquals(404,independent.send("GET",path,null,null,false).statusCode());
        assertEquals(404,independent.send("POST",path+"/decision",Map.of("outcome","NO_ACTION","explanation","处理说明","confirmed",true),token(),true).statusCode());
    }
}
