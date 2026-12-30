package com.competitionpartner;
import com.competitionpartner.modules.resume.mapper.ExperienceAwardMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000"})
class ExperienceAwardEditApiIT extends ExperienceLinkTestSupport {
    @MockitoSpyBean ExperienceAwardMapper awards;
    @AfterEach void resetAwards(){reset(awards);}
    Map<String,Object> body(long v,String name){var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",v);b.put("name",name);b.put("levelText","");b.put("awardedOn",null);return b;}
    JsonNode add(Client c,String id,long v,String name)throws Exception{return data(c.send("POST",path(id)+"/awards",body(v,name),key(),true),200);}
    String target(String id,String aid){return path(id)+"/awards/"+aid;}
    String aid(JsonNode view){return view.get("awards").get(0).get("awardId").asText();}
    JsonNode read(Client c,String id,long v)throws Exception{return data(c.send("GET",path(id)+"/revisions/"+v+"/awards",null,null,false),200);}
    @Test void editCreatesNewVersionWithoutChangingIdentityFirstRecordedTimeOrOldContent()throws Exception{
        var c=account();String id=createId(c);var first=add(c,id,1,"合成原奖项（非真实）");String a=aid(first);var command=body(2,"  合成修订奖项  ");command.put("levelText"," 自述等级 ");command.put("awardedOn","2024-02-29");
        var result=data(c.send("PATCH",target(id,a),command,key(),true),200);assertEquals(3,result.get("version").asInt());var now=result.get("awards").get(0);assertEquals(a,now.get("awardId").asText());assertEquals(first.get("awards").get(0).get("createdAt"),now.get("createdAt"));assertEquals("合成修订奖项",now.get("name").asText());assertEquals("USER_CLAIM",now.get("sourceType").asText());assertEquals("2024-02-29",now.get("awardedOn").asText());assertEquals(first,read(c,id,2));assertEquals("PRIVATE",data(c.send("GET",path(id),null,null,false),200).get("visibility").asText());assertEquals(1,c.list().get("total").asInt());
    }
    @Test void otherAwardsAndTeamOrEventReferenceRemainUnchanged()throws Exception{
        var c=account();String id=createId(c);var first=add(c,id,1,"合成A");String a=aid(first);var second=add(c,id,2,"合成B");var source=source(c,"TECHNOLOGY",true);associate(c,id,3,source);var team=current(c,id).get("association");
        var edited=data(c.send("PATCH",target(id,a),body(4,"合成A改版"),key(),true),200);assertEquals(2,edited.get("awards").size());assertEquals(second.get("awards").get(1),edited.get("awards").get(1));assertEquals(team,current(c,id).get("association"));
        data(c.send("POST",path(id)+"/team-link",command(5,"UNLINK",null),key(),true),200);data(c.send("POST",path(id)+"/event-link",Map.of("expectedVersion",6,"action","LINK","scopeId",Long.toString(source.scope()),"expectedCompetitionRevisionId",Long.toString(source.revision())),key(),true),200);var event=data(c.send("GET",path(id)+"/event-link",null,null,false),200).get("association");
        data(c.send("PATCH",target(id,a),body(7,"合成A再次改版"),key(),true),200);assertEquals(event,data(c.send("GET",path(id)+"/event-link",null,null,false),200).get("association"));assertEquals(first,read(c,id,2));
    }
    @Test void originalKeyReplaysExactVersionAndCannotBeReusedForAnotherAwardOrOperation()throws Exception{
        var c=account();String id=createId(c);String a=aid(add(c,id,1,"合成A"));var both=add(c,id,2,"合成B");String b=both.get("awards").get(1).get("awardId").asText();String k=key();var cmd=body(3,"合成改版");var saved=data(c.send("PATCH",target(id,a),cmd,k,true),200);data(patch(c,id,4,"合成后续内容",key()),200);cmd.put("name"," 合成改版 ");assertEquals(saved,data(c.send("PATCH",target(id,a),cmd,k,true),200));assertEquals(409,c.send("PATCH",target(id,b),cmd,k,true).statusCode());assertEquals(409,c.send("POST",path(id)+"/awards",cmd,k,true).statusCode());cmd.put("levelText","异文");assertEquals(409,c.send("PATCH",target(id,a),cmd,k,true).statusCode());assertEquals(5,history(c,id).get("total").asInt());
    }
    @Test void foreignParentForeignAwardAdminGuestCsrfAndDisabledAccountCannotEdit()throws Exception{
        var c=account();var other=account();String id=createId(c),foreignId=createId(other);String a=aid(add(c,id,1,"合成私有奖项")),foreign=aid(add(other,foreignId,1,"他人的合成奖项"));assertEquals(404,c.send("PATCH",target(id,foreign),body(2,"x"),key(),true).statusCode());
        db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();assertEquals(404,other.send("PATCH",target(id,a),body(2,"x"),key(),true).statusCode());
        var guest=new Client();guest.token();assertEquals(401,guest.send("PATCH",target(id,a),body(2,"x"),key(),true).statusCode());assertEquals(403,c.send("PATCH",target(id,a),body(2,"x"),key(),false).statusCode());db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.send("PATCH",target(id,a),body(2,"x"),key(),true).statusCode());
    }
    @Test void strictInputsNoOpAndStaleVersionDoNotAppend()throws Exception{
        var c=account();String id=createId(c),a=aid(add(c,id,1,"合成A"));assertEquals(409,c.send("PATCH",target(id,a),body(2," 合成A "),key(),true).statusCode());assertEquals(409,c.send("PATCH",target(id,a),body(1,"x"),key(),true).statusCode());assertEquals(400,c.send("PATCH",target(id,"bad"),body(2,"x"),key(),true).statusCode());assertEquals(404,c.send("PATCH",target(id,UUID.randomUUID().toString()),body(2,"x"),key(),true).statusCode());
        for(String field:List.of("ownerId","awardId","sourceType","createdAt","visibility","verified")){var cmd=body(2,"x");cmd.put(field,"OFFICIAL");assertEquals(400,c.send("PATCH",target(id,a),cmd,key(),true).statusCode());}
        for(Object value:List.of("2",2.0,0,9007199254740992L)){var cmd=body(2,"x");cmd.put("expectedVersion",value);assertEquals(400,c.send("PATCH",target(id,a),cmd,key(),true).statusCode());}
        for(Object value:List.of("2026-02-30",123,"2026-01-01T00:00:00Z")){var cmd=body(2,"x");cmd.put("awardedOn",value);assertEquals(400,c.send("PATCH",target(id,a),cmd,key(),true).statusCode());}
        for(String field:List.of("name","levelText")){var cmd=body(2,"x");cmd.put(field,true);assertEquals(400,c.send("PATCH",target(id,a),cmd,key(),true).statusCode());cmd.remove(field);assertEquals(400,c.send("PATCH",target(id,a),cmd,key(),true).statusCode());}
        assertEquals(400,c.send("PATCH",target(id,a)+"?version=2",body(2,"x"),key(),true).statusCode());assertEquals(400,c.send("PATCH",target(id,a),body(2,"x"),null,true).statusCode());assertEquals(2,history(c,id).get("total").asInt());
    }
    @Test void concurrentSameKeyEditsProduceOneRevision()throws Exception{
        var c=account();String id=createId(c),a=aid(add(c,id,1,"合成A")),k=key();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var x=pool.submit(()->{start.await();return data(c.send("PATCH",target(id,a),body(2,"改版"),k,true),200);});var y=pool.submit(()->{start.await();return data(c.send("PATCH",target(id,a),body(2,"改版"),k,true),200);});start.countDown();assertEquals(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS));assertEquals(3,history(c,id).get("total").asInt());}finally{pool.shutdownNow();}
    }
    @Test void concurrentEditWithAddOrContentUpdateHasOneWinner()throws Exception{
        var c=account();for(boolean adding:new boolean[]{true,false}){String id=createId(c),a=aid(add(c,id,1,"合成A"));var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var x=pool.submit(()->{start.await();return c.send("PATCH",target(id,a),body(2,"改版"),key(),true).statusCode();});var y=pool.submit(()->{start.await();return adding?c.send("POST",path(id)+"/awards",body(2,"新增"),key(),true).statusCode():patch(c,id,2,"内容改版",key()).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(3,history(c,id).get("total").asInt());}finally{pool.shutdownNow();}}
    }
    @Test void copyInsertPointerAndReceiptFailuresRollBackAndOriginalKeyCanRetry()throws Exception{
        var c=account();for(int phase=0;phase<5;phase++){String id=createId(c),a=aid(add(c,id,1,"合成A")),k=key();var original=add(c,id,2,"合成B");var failure=new IllegalStateException("synthetic award edit rollback");
            if(phase==0)doThrow(failure).when(awards).copyExcept(id,3,4,a);if(phase==1)doThrow(failure).when(awards).insert(eq(c.user),eq(id),eq(4L),eq(a),any(),any());if(phase==2)doThrow(failure).when(links).copy(id,3,4);if(phase==3)doReturn(0).when(mapper).advance(c.user,id,3);if(phase==4)doThrow(failure).when(mapper).saveRevisionReceipt(eq(id),eq(k),anyString(),eq(4L));
            assertEquals(phase==3?409:500,c.send("PATCH",target(id,a),body(3,"合成改版"),k,true).statusCode());reset(awards,links,mapper);assertEquals(original,read(c,id,3));assertEquals(3,history(c,id).get("total").asInt());assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM experience_revision_awards WHERE experience_id=?",Integer.class,id));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM experience_revision_requests WHERE experience_id=? AND request_key=?",Integer.class,id,k));data(c.send("PATCH",target(id,a),body(3,"合成改版"),k,true),200);
        }
    }
    @Test void reachingAwardCapacityDoesNotBlockEditing()throws Exception{
        var c=account();String id=createId(c),a=aid(add(c,id,1,"合成A"));for(int i=0;i<19;i++)db.update("INSERT INTO experience_revision_awards(experience_id,revision_no,award_id,owner_id,name,level_text,created_at) VALUES(?,2,?,?,'合成容量夹具','',UTC_TIMESTAMP(6))",id,UUID.randomUUID().toString(),c.user);var result=data(c.send("PATCH",target(id,a),body(2,"合成修订"),key(),true),200);assertEquals(20,result.get("awards").size());assertEquals(409,c.send("POST",path(id)+"/awards",body(3,"超限新增"),key(),true).statusCode());
    }
    @Test void openApiDeclaresUpdateAsSeparateSchemaWithoutChangingAdd()throws Exception{
        var c=account();var r=c.http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(200,r.statusCode());var api=json.readTree(r.body());assertNotNull(api.get("paths").get("/api/v1/me/experiences/{id}/awards/{awardId}").get("patch"));assertNotNull(api.get("components").get("schemas").get("ExperienceAwardUpdate"));assertNotNull(api.get("components").get("schemas").get("ExperienceAwardAdd"));
    }
}
