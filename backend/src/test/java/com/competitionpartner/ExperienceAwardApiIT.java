package com.competitionpartner;

import com.competitionpartner.modules.resume.mapper.ExperienceAwardMapper;
import com.competitionpartner.modules.resume.service.ExperienceService;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000"})
class ExperienceAwardApiIT extends ExperienceLinkTestSupport {
    @MockitoSpyBean ExperienceAwardMapper awards;
    @MockitoSpyBean ExperienceService experiences;
    @AfterEach void resetAwards(){reset(awards,experiences);}
    Map<String,Object> award(long version,String name){var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",version);b.put("name",name);b.put("levelText","");b.put("awardedOn",null);return b;}
    JsonNode add(Client c,String id,long version,String name)throws Exception{return data(c.send("POST",path(id)+"/awards",award(version,name),key(),true),200);}
    JsonNode readAwards(Client c,String id)throws Exception{return data(c.send("GET",path(id)+"/awards",null,null,false),200);}
    Map<String,Object> event(long v,Source s){return Map.of("expectedVersion",v,"action","LINK","scopeId",Long.toString(s.scope()),"expectedCompetitionRevisionId",Long.toString(s.revision()));}
    @Test void overviewCountsOnlyCurrentOwnerRevisionsAndBoundsRecentAwards() throws Exception {
        var owner = account();
        var other = account();
        var url = "/me/experiences/overview";
        var id = createId(owner);
        for (int i=1; i<=5; i++) add(owner,id,i,"演示奖项"+i);
        var response = owner.send("GET",url,null,null,false);
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        var overview = data(response,200);
        assertEquals(5, overview.get("awards").asInt());
        assertEquals(4, overview.get("recentAwards").size());
        assertEquals(id, overview.get("recentAwards").get(0).get("experienceId").asText());
        assertEquals(1, overview.get("domains").get(0).get("amount").asInt());
        assertEquals(0, overview.get("published").get("amount").asInt());
        assertTrue(overview.get("published").get("publicId").isNull());
        var empty = data(other.send("GET",url,null,null,false),200);
        assertEquals(0, empty.get("domains").size());
        assertEquals(0, empty.get("awards").asInt());
        assertFalse(empty.toString().contains(id));
        assertEquals(400,other.send("GET",url+"?ownerId=1",null,null,false).statusCode());
    }
    @Test void emptyPrivateHistoryAndSeparateSelfClaimAwards()throws Exception{
        var c=account();String id=createId(c);var initial=c.send("GET",path(id)+"/awards",null,null,false);assertTrue(initial.headers().firstValue("Cache-Control").orElse("").contains("no-store"));assertEquals(0,data(initial,200).get("awards").size());
        var body=award(1,"  合成奖项（非真实）  ");body.put("levelText"," 用户自填等级 ");body.put("awardedOn","2024-02-29");
        var saved=data(c.send("POST",path(id)+"/awards",body,key(),true),200);assertEquals(2,saved.get("version").asInt());var a=saved.get("awards").get(0);assertEquals("合成奖项（非真实）",a.get("name").asText());assertEquals("USER_CLAIM",a.get("sourceType").asText());assertEquals("2024-02-29",a.get("awardedOn").asText());assertDoesNotThrow(()->UUID.fromString(a.get("awardId").asText()));assertEquals(Set.of("awardId","name","levelText","awardedOn","sourceType","createdAt"),a.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals(0,data(c.send("GET",path(id)+"/revisions/1/awards",null,null,false),200).get("awards").size());assertEquals(saved,readAwards(c,id));
        var content=data(c.send("GET",path(id),null,null,false),200);assertEquals("PRIVATE",content.get("visibility").asText());assertEquals("USER_CLAIM",content.get("sourceType").asText());assertEquals(1,c.list().get("total").asInt());assertEquals(2,history(c,id).get("total").asInt());
    }
    @Test void sameKeyReturnsExactOriginalVersionAfterLaterChangesAndRejectsCrossOperationReuse()throws Exception{
        var c=account();String id=createId(c);String k=key();var body=award(1,"合成奖项");var first=data(c.send("POST",path(id)+"/awards",body,k,true),200);add(c,id,2,"另一个合成奖项");body.put("name","  合成奖项  ");assertEquals(first,data(c.send("POST",path(id)+"/awards",body,k,true),200));body.put("levelText","不同内容");assertEquals(409,c.send("POST",path(id)+"/awards",body,k,true).statusCode());assertEquals(409,patch(c,id,3,"不同操作",k).statusCode());assertEquals(3,history(c,id).get("total").asInt());assertEquals(first,data(c.send("GET",path(id)+"/revisions/2/awards",null,null,false),200));
    }
    @Test void awardsSurviveAllContentAndAssociationRevisionEntrypoints()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);var first=add(c,id,1,"合成奖项A").get("awards").get(0);
        associate(c,id,2,s);assertEquals(first,readAwards(c,id).get("awards").get(0));add(c,id,3,"合成奖项B");assertNotNull(current(c,id).get("association").get("membershipId"));
        data(c.send("POST",path(id)+"/team-link",command(4,"UNLINK",null),key(),true),200);
        data(c.send("POST",path(id)+"/event-link",event(5,s),key(),true),200);add(c,id,6,"合成奖项C");assertFalse(data(c.send("GET",path(id)+"/event-link",null,null,false),200).get("association").isNull());
        data(c.send("POST",path(id)+"/event-link",Map.of("expectedVersion",7,"action","UNLINK"),key(),true),200);data(patch(c,id,8,"合成内容改版",key()),200);
        var now=readAwards(c,id);assertEquals(9,now.get("version").asInt());assertEquals(3,now.get("awards").size());assertEquals(first,now.get("awards").get(0));assertEquals(1,data(c.send("GET",path(id)+"/revisions/2/awards",null,null,false),200).get("awards").size());
    }
    @Test void otherAccountAndAdminCannotReadWriteOrReplayPrivateAwards()throws Exception{
        var owner=account();var other=account();String id=createId(owner);String k=key();data(owner.send("POST",path(id)+"/awards",award(1,"私有合成奖项"),k,true),200);
        db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();
        for(String suffix:List.of("/awards","/revisions/2/awards")){var r=other.send("GET",path(id)+suffix,null,null,false);assertEquals(404,r.statusCode());assertFalse(r.body().contains("私有合成奖项"));}
        assertEquals(404,other.send("POST",path(id)+"/awards",award(1,"私有合成奖项"),k,true).statusCode());assertEquals(2,history(owner,id).get("total").asInt());
    }
    @Test void guestCsrfDisabledAndUnknownVersionCannotAccess()throws Exception{
        var c=account();String id=createId(c);var guest=new Client();assertEquals(401,guest.send("GET",path(id)+"/awards",null,null,false).statusCode());guest.token();assertEquals(401,guest.send("POST",path(id)+"/awards",award(1,"x"),key(),true).statusCode());assertEquals(403,c.send("POST",path(id)+"/awards",award(1,"x"),key(),false).statusCode());assertEquals(404,c.send("GET",path(id)+"/revisions/2/awards",null,null,false).statusCode());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.send("GET",path(id)+"/awards",null,null,false).statusCode());assertEquals(401,c.send("POST",path(id)+"/awards",award(1,"x"),key(),true).statusCode());
    }
    @Test void strictInputsCannotInjectOwnersSourcesOrVerification()throws Exception{
        var c=account();String id=createId(c);
        for(String f:List.of("ownerId","actorId","sourceType","visibility","verified","awardId","evidenceId")){var b=award(1,"x");b.put(f,"OFFICIAL");assertEquals(400,c.send("POST",path(id)+"/awards",b,key(),true).statusCode());}
        for(String f:List.of("name","levelText"))for(Object v:List.of(1,true,List.of("x"))){var b=award(1,"x");b.put(f,v);assertEquals(400,c.send("POST",path(id)+"/awards",b,key(),true).statusCode());}
        for(Object v:List.of("2026-02-30","2026-11-22T00:00:00Z",123,"0000-01-01")){var b=award(1,"x");b.put("awardedOn",v);assertEquals(400,c.send("POST",path(id)+"/awards",b,key(),true).statusCode());}
        for(Object v:List.of(1.0,"1",0,-1,9007199254740992L)){var b=award(1,"x");b.put("expectedVersion",v);assertEquals(400,c.send("POST",path(id)+"/awards",b,key(),true).statusCode());}
        for(String k:new String[]{null,"short","unsafe.key1234567890"})assertEquals(400,c.send("POST",path(id)+"/awards",award(1,"x"),k,true).statusCode());
        for(String q:List.of("?page=1","?actor=1","?version=1&version=2")){assertEquals(400,c.send("GET",path(id)+"/awards"+q,null,null,false).statusCode());assertEquals(400,c.send("POST",path(id)+"/awards"+q,award(1,"x"),key(),true).statusCode());}
        assertEquals(0,readAwards(c,id).get("awards").size());assertEquals(1,history(c,id).get("total").asInt());
    }
    @Test void concurrentSameKeyCreatesExactlyOneAwardAndVersion()throws Exception{
        var c=account();String id=createId(c);String k=key();var body=award(1,"合成并发奖项");var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return data(c.send("POST",path(id)+"/awards",body,k,true),200);});var b=pool.submit(()->{start.await();return data(c.send("POST",path(id)+"/awards",body,k,true),200);});start.countDown();assertEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));assertEquals(2,history(c,id).get("total").asInt());assertEquals(1,readAwards(c,id).get("awards").size());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM experience_revision_requests WHERE experience_id=?",Integer.class,id));}finally{pool.shutdownNow();}
    }
    @Test void concurrentAwardAndContentEditHaveOneWinnerAndNoLostHistory()throws Exception{
        var c=account();String id=createId(c);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return c.send("POST",path(id)+"/awards",award(1,"合成并发奖项"),key(),true).statusCode();});var b=pool.submit(()->{start.await();return patch(c,id,1,"合成并发内容",key()).statusCode();});start.countDown();int aCode=a.get(20,TimeUnit.SECONDS),bCode=b.get(20,TimeUnit.SECONDS);assertEquals(Set.of(200,409),Set.of(aCode,bCode));assertEquals(aCode==200?1:0,readAwards(c,id).get("awards").size());assertEquals(2,history(c,id).get("total").asInt());}finally{pool.shutdownNow();}
    }
    @Test void sourceLockWaitCannotReusePreLockExperienceVersion()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);var checked=new CountDownLatch(1);
        // Observe the concrete service after its real SQL read; Mapper is an interface
        // proxy and has no concrete method for Mockito.callRealMethod().
        doAnswer(call->{var result=call.callRealMethod();checked.countDown();return result;}).when(experiences).read(c.user,id);
        var pool=Executors.newSingleThreadExecutor();
        try(var connection=datasource.getConnection()){
            connection.setAutoCommit(false);
            try(var lock=connection.prepareStatement("SELECT id FROM competition_scopes WHERE id=? FOR UPDATE")){lock.setLong(1,s.scope());lock.executeQuery().close();}
            var pending=pool.submit(()->c.send("POST",path(id)+"/event-link",event(1,s),key(),true).statusCode());
            assertTrue(checked.await(10,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->pending.get(250,TimeUnit.MILLISECONDS));
            add(c,id,1,"等待来源锁期间填写的合成奖项");connection.commit();
            assertEquals(409,pending.get(20,TimeUnit.SECONDS));assertEquals(2,history(c,id).get("total").asInt());assertEquals(1,readAwards(c,id).get("awards").size());
        }finally{pool.shutdownNow();reset(experiences);}
    }
    @Test void allWriteFailuresRollBackAwardContentPointerAndReceiptThenOriginalKeyCanRetry()throws Exception{
        var c=account();
        for(int phase=0;phase<5;phase++){
            String id=createId(c),k=key();var body=award(1,"合成回滚奖项");var failure=new IllegalStateException("synthetic award rollback");
            if(phase==0)doThrow(failure).when(awards).copy(id,1,2);
            if(phase==1)doThrow(failure).when(awards).insert(anyLong(),eq(id),eq(2L),anyString(),any(),any());
            if(phase==2)doThrow(failure).when(links).copy(id,1,2);
            if(phase==3)doReturn(0).when(mapper).advance(c.user,id,1);
            if(phase==4)doThrow(failure).when(mapper).saveRevisionReceipt(eq(id),eq(k),anyString(),eq(2L));
            assertEquals(phase==3?409:500,c.send("POST",path(id)+"/awards",body,k,true).statusCode());reset(awards,mapper,links);assertEquals(1,history(c,id).get("total").asInt());assertEquals(0,readAwards(c,id).get("awards").size());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM experience_revision_requests WHERE experience_id=?",Integer.class,id));data(c.send("POST",path(id)+"/awards",body,k,true),200);
        }
    }
    @Test void copyingAwardsFailureAlsoRollsBackAllExistingRevisionEntrypoints()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);add(c,id,1,"合成旧奖项");
        doThrow(new IllegalStateException("synthetic copy rollback")).when(awards).copy(id,2,3);
        assertEquals(500,patch(c,id,2,"合成新版",key()).statusCode());assertEquals(500,c.send("POST",path(id)+"/team-link",command(2,"LINK",Long.toString(s.membership())),key(),true).statusCode());assertEquals(500,c.send("POST",path(id)+"/event-link",event(2,s),key(),true).statusCode());reset(awards);
        assertEquals(2,history(c,id).get("total").asInt());assertTrue(current(c,id).get("association").isNull());assertTrue(data(c.send("GET",path(id)+"/event-link",null,null,false),200).get("association").isNull());assertEquals(1,readAwards(c,id).get("awards").size());
    }
    @Test void configuredLimitStopsNewAwardsButAllowsExactOldReceiptReplay()throws Exception{
        var c=account();String id=createId(c),k=key();var body=award(1,"合成奖项0");var first=data(c.send("POST",path(id)+"/awards",body,k,true),200);for(int i=1;i<20;i++)add(c,id,i+1,"合成奖项"+i);
        assertEquals(20,readAwards(c,id).get("awards").size());assertEquals(409,c.send("POST",path(id)+"/awards",award(21,"合成超限奖项"),key(),true).statusCode());assertEquals(first,data(c.send("POST",path(id)+"/awards",body,k,true),200));assertEquals(21,history(c,id).get("total").asInt());
    }
    @Test void sqlConstraintsAndOpenApiKeepOwnershipAndSelfClaimBoundary()throws Exception{
        var c=account();var other=account();String id=createId(c);add(c,id,1,"合成奖项");
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experience_revision_awards SET owner_id=? WHERE experience_id=?",other.user,id));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experience_revision_awards SET revision_no=99 WHERE experience_id=?",id));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experience_revision_awards SET source_type='OFFICIAL' WHERE experience_id=?",id));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experience_revision_awards SET name='' WHERE experience_id=?",id));
        var api=c.http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(200,api.statusCode());var paths=json.readTree(api.body()).get("paths");assertNotNull(paths.get("/api/v1/me/experiences/{id}/awards").get("post"));assertNotNull(paths.get("/api/v1/me/experiences/{id}/revisions/{version}/awards").get("get"));
    }
}
