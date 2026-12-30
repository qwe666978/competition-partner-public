package com.competitionpartner;

import com.competitionpartner.modules.resume.mapper.ExperienceMapper;
import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Isolated HTTP, sessions and real MySQL; synthetic self claims only. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000"})
class ExperienceApiIT extends ExperienceApiSupport {
    @Test void updateAppendsHistoryAndKeepsOneExperienceAndPrivateSource()throws Exception{
        var c=account();String id=createId(c);var saved=data(patch(c,id,1,"第二版自述",key()),200);assertEquals(2,saved.get("version").asInt());assertEquals("PRIVATE",saved.get("visibility").asText());assertEquals("USER_CLAIM",saved.get("sourceType").asText());assertEquals(saved,data(c.send("GET","/me/experiences/"+id,null,null,false),200));assertEquals(1,c.list().get("total").asInt());
        var h=history(c,id);assertEquals(2,h.get("total").asInt());assertEquals(2,h.get("items").get(0).get("version").asInt());assertEquals("第二版自述",h.get("items").get(0).get("title").asText());assertEquals(content().get("title"),h.get("items").get(1).get("title").asText());assertTrue(h.get("items").get(0).has("recordedAt"));assertFalse(h.toString().contains("requestHash"));
    }
    @Test void createAndUpdateReceiptsStayBoundToOriginalVersionAfterFurtherEdits()throws Exception{
        var c=account();String originalKey=key();var initial=data(c.create(content(),originalKey),201);String id=initial.get("id").asText(),editKey=key();var second=data(patch(c,id,1,"二版",editKey),200);data(patch(c,id,2,"三版",key()),200);
        assertEquals(initial,data(c.create(content(),originalKey),201));assertEquals(second,data(patch(c,id,1,"二版",editKey),200));assertEquals(3,history(c,id).get("total").asInt());assertEquals(409,patch(c,id,1,"不同内容",editKey).statusCode());assertEquals(409,patch(c,id,2,"二版",editKey).statusCode());assertEquals(409,patch(c,id,1,"旧版本",key()).statusCode());
    }
    @Test void updateAndHistoryRequireObjectOwnerEvenForAdmin()throws Exception{
        var owner=account();String id=createId(owner);var other=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();assertEquals(404,patch(other,id,1,"越权",key()).statusCode());assertEquals(404,other.send("GET","/me/experiences/"+id+"/revisions",null,null,false).statusCode());assertEquals(1,history(owner,id).get("total").asInt());
    }
    @Test void updateStrictInputCsrfQueriesAndDisabledAccount()throws Exception{
        var c=account();String id=createId(c),path="/me/experiences/"+id;assertEquals(403,c.send("PATCH",path,updateBody(1,"x"),key(),false).statusCode());
        for(Object v:List.of(0,-1,1.0,"1",true,new java.math.BigInteger("9007199254740992"))){var body=updateBody(1,"x");body.put("expectedVersion",v);assertEquals(400,c.send("PATCH",path,body,key(),true).statusCode());}
        for(String field:List.of("expectedVersion","content")){var body=updateBody(1,"x");body.remove(field);assertEquals(400,c.send("PATCH",path,body,key(),true).statusCode());}
        var spoof=updateBody(1,"x");spoof.put("ownerId",c.user);assertEquals(400,c.send("PATCH",path,spoof,key(),true).statusCode());assertEquals(400,patch(c,id,1,"x","short").statusCode());assertEquals(400,c.send("PATCH",path+"?x=1",updateBody(1,"x"),key(),true).statusCode());
        assertEquals(400,c.send("GET",path+"/revisions?page=1&page=2",null,null,false).statusCode());assertEquals(400,c.send("GET",path+"/revisions?size=51",null,null,false).statusCode());assertEquals(1,history(c,id).get("total").asInt());db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,patch(c,id,1,"x",key()).statusCode());assertEquals(401,c.send("GET",path+"/revisions",null,null,false).statusCode());
    }
    @Test void parallelSameVersionHasOneWinnerAndNoLostHistory()throws Exception{
        var c=account();String id=createId(c);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var a=pool.submit(()->{start.await();return patch(c,id,1,"甲",key()).statusCode();});var b=pool.submit(()->{start.await();return patch(c,id,1,"乙",key()).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(2,history(c,id).get("total").asInt());}finally{pool.shutdownNow();}
    }
    @Test void parallelSameUpdateKeyReplaysExactlyOneNewVersion()throws Exception{
        var c=account();String id=createId(c),k=key();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var a=pool.submit(()->{start.await();return data(patch(c,id,1,"二版",k),200);});var b=pool.submit(()->{start.await();return data(patch(c,id,1,"二版",k),200);});start.countDown();assertEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));assertEquals(2,history(c,id).get("total").asInt());}finally{pool.shutdownNow();}
    }
    @Test void receiptFailureRollsBackContentPointerAndRetryCanSucceed()throws Exception{
        var c=account();String id=createId(c),k=key();doThrow(new IllegalStateException("synthetic receipt failure")).when(mapper).saveRevisionReceipt(anyString(),anyString(),anyString(),anyLong());assertEquals(500,patch(c,id,1,"二版",k).statusCode());reset(mapper);assertEquals(1,history(c,id).get("total").asInt());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM experience_revisions WHERE experience_id=?",Integer.class,id));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM experience_revision_requests WHERE experience_id=?",Integer.class,id));assertEquals(2,data(patch(c,id,1,"二版",k),200).get("version").asInt());
    }
    @Test void historyPaginationIsPrivateAndDoesNotModifyOldRevisions()throws Exception{
        var c=account();String id=createId(c);for(int v=1;v<4;v++)data(patch(c,id,v,"版本"+(v+1),key()),200);var h=data(c.send("GET","/me/experiences/"+id+"/revisions?page=2&size=2",null,null,false),200);assertEquals(4,h.get("total").asInt());assertEquals(2,h.get("items").size());assertEquals(2,h.get("items").get(0).get("version").asInt());assertEquals(1,h.get("items").get(1).get("version").asInt());assertTrue(c.send("GET","/me/experiences/"+id+"/revisions",null,null,false).headers().firstValue("Cache-Control").orElse("").contains("no-store"));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experiences SET version=0 WHERE id=?",id));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experience_revisions SET revision_no=0 WHERE experience_id=?",id));
    }
    @Test void versionExhaustionAndSqlUpperBoundDoNotOverflow()throws Exception{
        var c=account();String id=createId(c);db.update("INSERT INTO experience_revisions SELECT experience_id,9007199254740991,title,category_code,role_text,result_text,start_date,end_date,source_type,recorded_at FROM experience_revisions WHERE experience_id=? AND revision_no=1",id);db.update("UPDATE experiences SET version=9007199254740991 WHERE id=?",id);assertEquals(409,patch(c,id,9007199254740991L,"不能溢出",key()).statusCode());assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experiences SET version=9007199254740992 WHERE id=?",id));
    }
    @Test void pointerConflictRollsBackNewRevisionAndGuestCannotReadHistory()throws Exception{
        var c=account();String id=createId(c);doReturn(0).when(mapper).advance(anyLong(),anyString(),anyLong());assertEquals(409,patch(c,id,1,"冲突",key()).statusCode());reset(mapper);assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM experience_revisions WHERE experience_id=?",Integer.class,id));var guest=new Client();guest.token();assertEquals(401,patch(guest,id,1,"越权",key()).statusCode());assertEquals(401,guest.send("GET","/me/experiences/"+id+"/revisions",null,null,false).statusCode());
    }
    @Test void privateCreateListDetailAndReadDoesNotWrite()throws Exception{
        var c=account();assertEquals(0,c.list().get("total").asInt());var r=c.create(content(),key());var item=data(r,201);
        assertEquals("PRIVATE",item.get("visibility").asText());assertEquals("USER_CLAIM",item.get("sourceType").asText());assertEquals(1,item.get("version").asInt());assertFalse(item.has("ownerId"));assertFalse(item.has("requestHash"));assertTrue(r.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertEquals(item,data(c.send("GET","/me/experiences/"+item.get("id").asText(),null,null,false),200));assertEquals(1,c.list().get("total").asInt());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM experience_revisions r JOIN experiences e ON e.id=r.experience_id WHERE e.owner_id=?",Integer.class,c.user));
    }
    @Test void idempotentRetryAndConflictAndIndependentUsers()throws Exception{
        var c=account();var other=account();String k=key();var first=data(c.create(content(),k),201);assertEquals(first,data(c.create(content(),k),201));var changed=content();changed.put("title","另一次自述");assertEquals(409,c.create(changed,k).statusCode());assertNotEquals(first.get("id"),data(other.create(content(),k),201).get("id"));assertEquals(1,c.list().get("total").asInt());
    }
    @Test void concurrentSameKeyCreatesExactlyOneRevision()throws Exception{
        var c=account();String k=key();var latch=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{latch.await();return data(c.create(content(),k),201);});var b=pool.submit(()->{latch.await();return data(c.create(content(),k),201);});latch.countDown();assertEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));assertEquals(1,c.list().get("total").asInt());}finally{pool.shutdownNow();}
    }
    @Test void otherAccountAndAdminCannotReadPrivateObjectOrSpoofOwnership()throws Exception{
        var owner=account();var other=account();String id=data(owner.create(content(),key()),201).get("id").asText();
        assertEquals(404,other.send("GET","/me/experiences/"+id,null,null,false).statusCode());db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();assertEquals(404,other.send("GET","/me/experiences/"+id,null,null,false).statusCode());
        for(String f:List.of("ownerId","actorId","visibility","sourceType","version","teamId")){var b=content();b.put(f,"PUBLIC");assertEquals(400,other.create(b,key()).statusCode());}assertEquals(0,other.list().get("total").asInt());
    }
    @Test void guestCsrfDisabledAndLogoutCannotAccess()throws Exception{
        var guest=new Client();assertEquals(401,guest.send("GET","/me/experiences",null,null,false).statusCode());guest.token();assertEquals(401,guest.create(content(),key()).statusCode());var c=account();assertEquals(403,c.send("POST","/me/experiences",content(),key(),false).statusCode());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.create(content(),key()).statusCode());assertEquals(401,c.send("GET","/me/experiences",null,null,false).statusCode());
    }
    @Test void invalidDatesKeysFieldsAndPaginationDoNotCreateRows()throws Exception{
        var c=account();for(String k:new String[]{null,"short","bad.key_1234567890"})assertEquals(400,c.create(content(),k).statusCode());
        for(String f:List.of("title","categoryCode","roleText","resultText")){var b=content();b.remove(f);assertEquals(400,c.create(b,key()).statusCode());}
        for(Object date:List.of("2026-02-30","2026-11-22T12:00:00Z",123)){var b=content();b.put("startDate",date);assertEquals(400,c.create(b,key()).statusCode());}
        var reversed=content();reversed.put("startDate","2026-02-02");reversed.put("endDate","2026-02-01");assertEquals(400,c.create(reversed,key()).statusCode());
        for(String q:List.of("?ownerId=1","?page=0","?size=51","?page=1&page=2","?page=1.0"))assertEquals(400,c.send("GET","/me/experiences"+q,null,null,false).statusCode());assertEquals(400,c.send("POST","/me/experiences?x=1",content(),key(),true).statusCode());assertEquals(0,c.list().get("total").asInt());
    }
    @Test void revisionFailureRollsBackParentAndReceiptAndCanRetry()throws Exception{
        var c=account();String k=key();doThrow(new IllegalStateException("synthetic revision failure")).when(mapper).revision(anyString(),any());assertEquals(500,c.create(content(),k).statusCode());reset(mapper);assertEquals(0,c.list().get("total").asInt());data(c.create(content(),k),201);assertEquals(1,c.list().get("total").asInt());
    }
    @Test void paginationAndSqlConstraints()throws Exception{
        var c=account();for(int i=0;i<3;i++)data(c.create(content(),key()),201);var page=data(c.send("GET","/me/experiences?page=2&size=2",null,null,false),200);assertEquals(3,page.get("total").asInt());assertEquals(1,page.get("items").size());assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experiences SET visibility='PUBLIC' WHERE owner_id=?",c.user));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experience_revisions r JOIN experiences e ON e.id=r.experience_id SET r.source_type='VERIFIED' WHERE e.owner_id=?",c.user));
    }
    @Test void explicitStringsValidDatesAndCanonicalRetry()throws Exception{
        var c=account();for(String field:List.of("title","categoryCode","roleText","resultText"))for(Object value:List.of(123,true,List.of("x"))){var b=content();b.put(field,value);assertEquals(400,c.create(b,key()).statusCode());}
        var b=content();b.put("startDate","2026-01-01");b.put("endDate","2026-02-01");String k=key();var saved=data(c.create(b,k),201);assertEquals("2026-01-01",saved.get("startDate").asText());b.put("title","  "+b.get("title")+"  ");assertEquals(saved,data(c.create(b,k),201));
    }
    @Test void logoutAndPublicPathsDoNotExposePrivateResume()throws Exception{
        var c=account();String id=data(c.create(content(),key()),201).get("id").asText();assertEquals(404,c.send("GET","/users/"+c.user+"/resume",null,null,false).statusCode());assertEquals(204,c.send("POST","/auth/logout",null,null,true).statusCode());assertEquals(401,c.send("GET","/me/experiences/"+id,null,null,false).statusCode());
    }
    @Test void openApiKeepsExperienceSchemasDistinct()throws Exception{
        var c=new Client();var r=c.http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,r.statusCode());var doc=json.readTree(r.body());assertTrue(doc.get("paths").has("/api/v1/me/experiences"));var schemas=doc.get("components").get("schemas");assertTrue(schemas.get("PrivateExperienceCreate").get("properties").has("startDate"));assertTrue(schemas.get("PrivateExperienceItem").get("properties").has("sourceType"));assertTrue(schemas.has("PrivateExperiencePage"));
    }
}
