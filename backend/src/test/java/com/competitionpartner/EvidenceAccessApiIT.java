package com.competitionpartner;
import com.competitionpartner.modules.resume.mapper.EvidenceAccessMapper;
import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000","app.test.evidence-access=true"})
class EvidenceAccessApiIT extends EvidenceReviewTestSupport {
 @MockitoSpyBean EvidenceAccessMapper access;
 @MockitoSpyBean com.competitionpartner.modules.resume.service.PrivateEvidenceStore storageSpy;
 @AfterEach void resetAccess(){reset(access,storageSpy);}
 String task(String id){return "/admin/evidence-review-tasks/"+id;}
 Client reviewer(String role)throws Exception{var c=account();db.update("INSERT INTO user_roles VALUES(?,?)",c.user,role);data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();return c;}
 String request(Client c,String id,String f)throws Exception{return submit(c,id,1,null,List.of(f),key()).get("requestId").asText();}
 void claim(Client c,String r)throws Exception{data(c.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),key(),true),200);}
 void stop(Client c,String id,String r)throws Exception{data(c.send("POST",root(id,1)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",2),key(),true),200);}
 int audits(String r){return db.queryForObject("SELECT COUNT(*) FROM evidence_review_access_audit WHERE request_id=?",Integer.class,r);}
 @Test void queueIsMinimalAndOnlyAssigneeCanReadSelectedFiles()throws Exception{
  var o=account();var a=reviewer("MODERATOR");var b=reviewer("ADMIN");String id=createId(o),f=file(o,id,1,null),hidden=file(o,id,1,null),r=request(o,id,f);
  var queue=data(a.send("GET","/admin/evidence-review-tasks",null,null,false),200);assertFalse(queue.toString().contains("合成"));assertFalse(queue.toString().contains(f));assertFalse(queue.toString().contains("experienceId"));assertTrue(queue.toString().contains(r));assertEquals(404,a.send("GET",task(r),null,null,false).statusCode());claim(a,r);
  var d=data(a.send("GET",task(r),null,null,false),200);assertEquals(1,d.get("files").size());assertEquals(f,d.get("files").get(0).get("fileId").asText());assertFalse(d.toString().contains("ownerId"));assertEquals(404,b.send("GET",task(r),null,null,false).statusCode());assertEquals(404,a.send("GET",task(r)+"/files/"+hidden+"/download",null,null,false).statusCode());
  var response=a.http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+task(r)+"/files/"+f+"/download")).GET().build(),HttpResponse.BodyHandlers.ofByteArray());assertEquals(200,response.statusCode());assertArrayEquals(EvidenceContentTest.image("png"),response.body());assertTrue(response.headers().firstValue("Content-Disposition").orElseThrow().startsWith("attachment;"));assertEquals(3,audits(r));
 }
 @Test void withdrawAfterClaimRevokesReadDownloadAndOldClaimReplay()throws Exception{
  var o=account();var a=reviewer("MODERATOR");String id=createId(o),f=file(o,id,1,null),r=request(o,id,f),k=key();var receipt=data(a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),k,true),200);assertEquals(receipt,data(a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),k,true),200));assertEquals(1,audits(r));stop(o,id,r);assertEquals(404,a.send("GET",task(r),null,null,false).statusCode());assertEquals(404,a.send("GET",task(r)+"/files/"+f+"/download",null,null,false).statusCode());assertEquals(404,a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),k,true).statusCode());assertEquals("WITHDRAWN",detail(o,id,1,r).get("request").get("status").asText());
 }
 @Test void noSelfReviewNoOrdinaryUserNoCsrfAndLiveRoleRemoval()throws Exception{
  var o=reviewer("ADMIN");var ordinary=account();var a=reviewer("MODERATOR");String id=createId(o),f=file(o,id,1,null),r=request(o,id,f);
  assertEquals(404,o.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),key(),true).statusCode());assertEquals(403,ordinary.send("GET",task(r),null,null,false).statusCode());assertEquals(403,a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),key(),false).statusCode());claim(a,r);db.update("DELETE FROM user_roles WHERE user_id=? AND role='MODERATOR'",a.user);assertEquals(401,a.send("GET",task(r),null,null,false).statusCode());
 }
 @Test void concurrentReviewersHaveOneWinnerAndSingleAssignment()throws Exception{
  var o=account();var a=reviewer("MODERATOR");var b=reviewer("ADMIN");String id=createId(o),r=request(o,id,file(o,id,1,null));var pool=Executors.newFixedThreadPool(2);try{var x=pool.submit(()->a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),key(),true).statusCode());var y=pool.submit(()->b.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),key(),true).statusCode());var codes=new ArrayList<>(List.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(1,audits(r));}finally{pool.shutdownNow();}
 }
 @Test void auditFailureReturnsNoPrivateDataAndRollsBackClaim()throws Exception{
  var o=account();var a=reviewer("MODERATOR");String id=createId(o),f=file(o,id,1,null),r=request(o,id,f),k=key();doThrow(new IllegalStateException("synthetic audit failure")).when(access).audit(anyString(),anyLong(),anyString(),nullable(String.class),any());assertEquals(500,a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),k,true).statusCode());reset(access);assertNull(db.queryForObject("SELECT reviewer_id FROM evidence_review_requests WHERE id=?",Long.class,r));data(a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1),k,true),200);
  doThrow(new IllegalStateException("synthetic audit failure")).when(access).audit(anyString(),anyLong(),anyString(),nullable(String.class),any());var read=a.send("GET",task(r),null,null,false);assertEquals(500,read.statusCode());assertFalse(read.body().contains("合成自述"));assertEquals(500,a.send("GET",task(r)+"/files/"+f+"/download",null,null,false).statusCode());reset(access);assertEquals(1,audits(r));
 }
 @Test void withdrawalCommittedFirstBlocksWaitingRead()throws Exception{
  var o=account();var a=reviewer("MODERATOR");String id=createId(o),f=file(o,id,1,null),r=request(o,id,f);claim(a,r);
  try(var connection=datasource.getConnection()){connection.setAutoCommit(false);try(var s=connection.prepareStatement("SELECT id FROM users WHERE id=? FOR UPDATE")){s.setLong(1,o.user);s.executeQuery().close();}
   var pool=Executors.newSingleThreadExecutor();try{var future=pool.submit(()->a.send("GET",task(r),null,null,false).statusCode());Thread.sleep(150);try(var s=connection.prepareStatement("UPDATE evidence_review_requests SET status='WITHDRAWN',withdrawn_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=?")){s.setString(1,r);s.executeUpdate();}connection.commit();assertEquals(404,future.get(20,TimeUnit.SECONDS));assertEquals(1,audits(r));}finally{pool.shutdownNow();}
  }
 }
 @Test void downloadHoldsConsentLockUntilAuditCommitThenRevocationBlocksNewRead()throws Exception{
  var o=account();var a=reviewer("MODERATOR");String id=createId(o),f=file(o,id,1,null),r=request(o,id,f);claim(a,r);var reached=new CountDownLatch(1);var release=new CountDownLatch(1);
  doAnswer(inv->{reached.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return inv.callRealMethod();}).when(storageSpy).read(eq(f),anyLong(),anyString());
  var pool=Executors.newFixedThreadPool(2);try{var read=pool.submit(()->a.send("GET",task(r)+"/files/"+f+"/download",null,null,false).statusCode());assertTrue(reached.await(10,TimeUnit.SECONDS));var withdrawn=pool.submit(()->{stop(o,id,r);return true;});Thread.sleep(150);assertFalse(withdrawn.isDone());release.countDown();assertEquals(200,read.get(20,TimeUnit.SECONDS));assertTrue(withdrawn.get(20,TimeUnit.SECONDS));assertEquals(404,a.send("GET",task(r),null,null,false).statusCode());}finally{release.countDown();pool.shutdownNow();reset(access);}
 }
 @Test void strictClaimAndQueueInputsAreRejected()throws Exception{
  var o=account();var a=reviewer("ADMIN");String id=createId(o),r=request(o,id,file(o,id,1,null));for(Object v:List.of("1",1.0,0))assertEquals(400,a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",v),key(),true).statusCode());assertEquals(400,a.send("POST",task(r)+"/claim",Map.of("expectedRequestVersion",1,"reviewerId",a.user),key(),true).statusCode());assertEquals(400,a.send("GET","/admin/evidence-review-tasks?scope=ALL",null,null,false).statusCode());assertEquals(400,a.send("GET",task(r)+"?owner=1",null,null,false).statusCode());
 }
 @Test void awardReviewExcludesOtherAwardsAndPrivateRoleResults()throws Exception{
  var o=account();var a=reviewer("MODERATOR");String id=createId(o);
  var first=data(o.send("POST","/me/experiences/"+id+"/awards",Map.of("expectedVersion",1,"name","合成目标奖项","levelText",""),key(),true),200);String aid=first.get("awards").get(0).get("awardId").asText();
  data(o.send("POST","/me/experiences/"+id+"/awards",Map.of("expectedVersion",2,"name","不应暴露的其他奖项","levelText",""),key(),true),200);
  String f=file(o,id,3,aid),r=submit(o,id,3,aid,List.of(f),key()).get("requestId").asText();claim(a,r);var d=data(a.send("GET",task(r),null,null,false),200);
  assertEquals(aid,d.get("award").get("awardId").asText());assertTrue(d.get("content").get("roleText").isNull());assertTrue(d.get("content").get("resultText").isNull());assertFalse(d.toString().contains("不应暴露"));
 }}
