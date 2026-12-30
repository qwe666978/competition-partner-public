package com.competitionpartner;
import com.competitionpartner.modules.resume.mapper.EvidenceReviewMapper;
import com.competitionpartner.modules.resume.service.PrivateEvidenceStore;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000"})
class EvidenceReviewApiIT extends EvidenceReviewTestSupport {
    @Test void immutableSelectionExplicitConsentAndLaterFilesNeverJoinTheRequest()throws Exception{
        var c=account();String id=createId(c),a=file(c,id,1,null);var submitted=submit(c,id,1,null,List.of(a),key());String r=submitted.get("requestId").asText();file(c,id,1,null);
        var d=detail(c,id,1,r);assertEquals(1,d.get("files").size());assertEquals(a,d.get("files").get(0).get("fileId").asText());assertEquals("EVIDENCE_REVIEW_V1",d.get("request").get("policyVersion").asText());assertFalse(d.toString().contains("sha256"));assertFalse(d.toString().contains("requestHash"));assertEquals("PENDING",d.get("request").get("status").asText());
        data(patch(c,id,1,"合成新内容版本",key()),200);assertEquals(1,detail(c,id,1,r).get("files").size());assertEquals(0,data(c.send("GET",root(id,2),null,null,false),200).get("total").asInt());assertEquals(2,history(c,id).get("total").asInt());
    }
    @Test void withdrawReleasesPendingSlotAndOriginalReceiptsNeverRestoreConsent()throws Exception{
        var c=account();String id=createId(c),a=file(c,id,1,null),sk=key(),wk=key();var original=submit(c,id,1,null,List.of(a),sk);String r=original.get("requestId").asText();assertEquals(409,c.send("POST",root(id,1),body(null,List.of(a)),key(),true).statusCode());var stopped=withdraw(c,id,1,r,wk);assertEquals("WITHDRAWN",detail(c,id,1,r).get("request").get("status").asText());assertEquals(original,submit(c,id,1,null,List.of(a),sk));assertEquals(stopped,withdraw(c,id,1,r,wk));
        assertEquals(409,c.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",1),key(),true).statusCode());String next=submit(c,id,1,null,List.of(a),key()).get("requestId").asText();assertNotEquals(r,next);assertEquals("WITHDRAWN",detail(c,id,1,r).get("request").get("status").asText());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM experience_evidence WHERE experience_id=?",Integer.class,id));assertEquals(2,data(c.send("GET",root(id,1),null,null,false),200).get("total").asInt());
    }
    @Test void rejectsMixedPurposesForeignVersionsAndOtherOwnersFiles()throws Exception{
        var c=account();var other=account();String id=createId(c),foreign=createId(other),a=file(c,id,1,null),b=file(other,foreign,1,null);
        String aid=data(c.send("POST","/me/experiences/"+id+"/awards",Map.of("expectedVersion",1,"name","合成奖项","levelText",""),key(),true),200).get("awards").get(0).get("awardId").asText();String awardFile=file(c,id,2,aid),whole=file(c,id,2,null);
        assertEquals(404,c.send("POST",root(id,1),body(null,List.of(b)),key(),true).statusCode());assertEquals(404,c.send("POST",root(id,2),body(null,List.of(a)),key(),true).statusCode());assertEquals(404,c.send("POST",root(id,2),body(null,List.of(awardFile)),key(),true).statusCode());assertEquals(404,c.send("POST",root(id,2),body(aid,List.of(whole)),key(),true).statusCode());
        submit(c,id,2,aid,List.of(awardFile),key());submit(c,id,2,null,List.of(whole),key());assertEquals(2,data(c.send("GET",root(id,2),null,null,false),200).get("total").asInt());
    }
    @Test void accountObjectPermissionCsrfAndRolesNeverAuthorizePrivateData()throws Exception{
        var c=account();var other=account();String id=createId(c),a=file(c,id,1,null),r=submit(c,id,1,null,List.of(a),key()).get("requestId").asText();
        assertEquals(404,other.send("GET",root(id,1),null,null,false).statusCode());assertEquals(404,other.send("GET",root(id,1)+"/"+r,null,null,false).statusCode());assertEquals(404,other.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",1),key(),true).statusCode());assertEquals(403,c.send("POST",root(id,1),body(null,List.of(a)),key(),false).statusCode());var guest=new Client();guest.token();assertEquals(401,guest.send("POST",root(id,1),body(null,List.of(a)),key(),true).statusCode());
        db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();assertEquals(404,other.send("GET",root(id,1)+"/"+r,null,null,false).statusCode());assertEquals(404,other.send("GET","/me/experiences/"+id+"/revisions/1/evidence/"+a+"/download",null,null,false).statusCode());db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.send("GET",root(id,1)+"/"+r,null,null,false).statusCode());
    }
    @Test void strictConsentSelectionVersionQueryAndUnknownFieldsNeverCreateRecords()throws Exception{
        var c=account();String id=createId(c),a=file(c,id,1,null);
        for(Object consent:List.of(false,"true",1)){var b=body(null,List.of(a));b.put("consentAccepted",consent);assertEquals(400,c.send("POST",root(id,1),b,key(),true).statusCode());}
        var omitted=body(null,List.of(a));omitted.remove("consentAccepted");assertEquals(400,c.send("POST",root(id,1),omitted,key(),true).statusCode());for(var ids:List.of(List.<String>of(),List.of(a,a),List.of("bad"),Collections.nCopies(6,a)))assertEquals(400,c.send("POST",root(id,1),body(null,ids),key(),true).statusCode());
        var unknown=body(null,List.of(a));unknown.put("reviewerId",c.user);assertEquals(400,c.send("POST",root(id,1),unknown,key(),true).statusCode());assertEquals(400,c.send("POST",root(id,1)+"?owner=1",body(null,List.of(a)),key(),true).statusCode());assertEquals(400,c.send("POST",root(id,1),body(null,List.of(a)),"short",true).statusCode());assertEquals(404,c.send("POST",root(id,999),body(null,List.of(a)),key(),true).statusCode());
        assertEquals(0,data(c.send("GET",root(id,1),null,null,false),200).get("total").asInt());String r=submit(c,id,1,null,List.of(a),key()).get("requestId").asText();for(Object version:List.of("1",1.0,0,9007199254740992L))assertEquals(400,c.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",version),key(),true).statusCode());assertEquals(409,c.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",2),key(),true).statusCode());
    }
    @Test void keysBindOperationTargetVersionAndCanonicalSelection()throws Exception{
        var c=account();String id=createId(c),a=file(c,id,1,null),b=file(c,id,1,null),k=key();var first=submit(c,id,1,null,List.of(a,b),k);assertEquals(first,submit(c,id,1,null,List.of(b,a),k));assertEquals(409,c.send("POST",root(id,1),body(null,List.of(a)),k,true).statusCode());String r=first.get("requestId").asText();assertEquals(409,c.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",1),k,true).statusCode());
        data(patch(c,id,1,"合成新版",key()),200);String fresh=file(c,id,2,null);assertEquals(409,c.send("POST",root(id,2),body(null,List.of(fresh)),k,true).statusCode());
    }
    @Test void sameKeyConcurrencyIsOneRequestAndDifferentKeysHaveOnePendingWinner()throws Exception{
        var c=account();for(boolean same:new boolean[]{true,false}){String id=createId(c),a=file(c,id,1,null),k=key();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var x=pool.submit(()->{start.await();return c.send("POST",root(id,1),body(null,List.of(a)),k,true);});var y=pool.submit(()->{start.await();return c.send("POST",root(id,1),body(null,List.of(a)),same?k:key(),true);});start.countDown();var rx=x.get(20,TimeUnit.SECONDS);var ry=y.get(20,TimeUnit.SECONDS);if(same)assertEquals(data(rx,200),data(ry,200));else{var codes=new ArrayList<>(List.of(rx.statusCode(),ry.statusCode()));Collections.sort(codes);assertEquals(List.of(200,409),codes);}assertEquals(1,data(c.send("GET",root(id,1),null,null,false),200).get("total").asInt());}finally{pool.shutdownNow();}}
    }
    @Test void concurrentWithdrawalsOnlyOneNewCommandWins()throws Exception{
        var c=account();String id=createId(c),a=file(c,id,1,null),r=submit(c,id,1,null,List.of(a),key()).get("requestId").asText();var pool=Executors.newFixedThreadPool(2);try{var x=pool.submit(()->c.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",1),key(),true).statusCode());var y=pool.submit(()->c.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",1),key(),true).statusCode());var codes=new ArrayList<>(List.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals("WITHDRAWN",detail(c,id,1,r).get("request").get("status").asText());}finally{pool.shutdownNow();}
    }
    @Test void transactionFailuresRollbackSubmissionAndWithdrawalAndOriginalKeyCanRetry()throws Exception{
        var c=account();String id=createId(c),a=file(c,id,1,null),k=key();doThrow(new IllegalStateException("synthetic failure")).when(reviews).selectFile(anyString(),anyString());assertEquals(500,c.send("POST",root(id,1),body(null,List.of(a)),k,true).statusCode());reset(reviews);assertEquals(0,data(c.send("GET",root(id,1),null,null,false),200).get("total").asInt());
        doThrow(new IllegalStateException("synthetic failure")).when(reviews).remember(anyString(),anyString(),anyString(),anyLong(),anyString(),any());assertEquals(500,c.send("POST",root(id,1),body(null,List.of(a)),k,true).statusCode());reset(reviews);String r=submit(c,id,1,null,List.of(a),k).get("requestId").asText();String wk=key();doThrow(new IllegalStateException("synthetic failure")).when(reviews).remember(anyString(),anyString(),anyString(),anyLong(),anyString(),any());assertEquals(500,c.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",1),wk,true).statusCode());reset(reviews);assertEquals("PENDING",detail(c,id,1,r).get("request").get("status").asText());withdraw(c,id,1,r,wk);
    }
    @Test void corruptStorageBlocksNewConsentButDoesNotBlockWithdrawalOrReplay()throws Exception{
        var c=account();String id=createId(c),a=file(c,id,1,null),k=key();Files.write(ROOT.resolve(a+".bin"),new byte[]{1});assertEquals(409,c.send("POST",root(id,1),body(null,List.of(a)),k,true).statusCode());Files.write(ROOT.resolve(a+".bin"),EvidenceContentTest.image("png"));var first=submit(c,id,1,null,List.of(a),k);Files.delete(ROOT.resolve(a+".bin"));assertEquals(first,submit(c,id,1,null,List.of(a),k));withdraw(c,id,1,first.get("requestId").asText(),key());
    }
    @Test void paginationAndDatabaseIntegrityRemainEnforced()throws Exception{
        var c=account();String id=createId(c),a=file(c,id,1,null);String r=submit(c,id,1,null,List.of(a),key()).get("requestId").asText();withdraw(c,id,1,r,key());submit(c,id,1,null,List.of(a),key());assertEquals(1,data(c.send("GET",root(id,1)+"?page=2&size=1",null,null,false),200).get("items").size());for(String q:List.of("?page=0","?size=51","?page=1&page=2","?unknown=1"))assertEquals(400,c.send("GET",root(id,1)+q,null,null,false).statusCode());
        data(patch(c,id,1,"合成另一版",key()),200);String fresh=file(c,id,2,null);assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("INSERT INTO evidence_review_files(request_id,experience_id,revision_no,file_id) VALUES(?,?,1,?)",r,id,fresh));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("INSERT INTO evidence_review_requests(id,experience_id,revision_no,owner_id,policy_version,consented_at) VALUES(?,?,1,?,'EVIDENCE_REVIEW_V1',UTC_TIMESTAMP(6))",key(),id,c.user));
    }
    @Test void openApiUsesDistinctSchemasAndExposesNoReviewerReadingRoutes()throws Exception{
        var c=account();var response=c.http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());var doc=json.readTree(response.body());
        String path="/api/v1/me/experiences/{id}/revisions/{version}/evidence-reviews";
        assertEquals("#/components/schemas/EvidenceReviewSubmit",doc.get("paths").get(path).get("post").get("requestBody").get("content").get("application/json").get("schema").get("$ref").asText());
        var properties=doc.get("components").get("schemas").get("EvidenceReviewSubmit").get("properties");for(String field:List.of("fileIds","awardId","policyVersion","consentAccepted"))assertTrue(properties.has(field));assertFalse(properties.has("reviewerId"));assertTrue(doc.get("components").get("schemas").get("EvidenceReviewWithdraw").get("properties").has("expectedRequestVersion"));
        assertFalse(doc.get("paths").toString().contains("/admin/evidence-reviews"));
    }
}
