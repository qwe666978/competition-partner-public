package com.competitionpartner;
import com.competitionpartner.modules.review.mapper.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true","app.review-appeals.enabled=true","app.review-appeal-access.enabled=true","app.review-appeal-decisions.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewAppealDecisionApiIT extends ReviewAppealAccessTestSupport {
 @MockitoSpyBean ReviewAppealDecisionMapper decisions;
 @MockitoSpyBean ReviewAppealAccessMapper access;
 @AfterEach void resetDecisionSpies(){reset(decisions,access);}
 Map<String,Object> body(String outcome){return new LinkedHashMap<>(Map.of("policyVersion","REVIEW_APPEAL_DECISION_V1","outcome",outcome,"explanation","双方可见合成处理说明，不代表认定造假","confirmed",true));}
 String command(Case c){return task(c)+"/decision";}
 String authorResult(Case c){return "/me/teams/"+c.f().source().team()+"/reviews/"+c.f().b().user+"/appeal-decision";}
 long rows(Case c){return db.queryForObject("SELECT COUNT(*) FROM review_appeal_decisions WHERE appeal_id=?",Long.class,c.id());}
 Client assigned(Case c)throws Exception{authorize(c);var r=reviewer("MODERATOR");data(r.send("POST",task(c)+"/claim",claimBody(),key(),true),200);return r;}
 @Test void hideClosesAccessAndReturnsOnlyThreePartyFields()throws Exception{
  var c=submitted();var r=assigned(c);var first=db.queryForObject("SELECT first_displayed_at FROM review_score_disclosures WHERE team_id=?",java.sql.Timestamp.class,c.f().source().team());
  var receipt=data(r.send("POST",command(c),body("HIDE_RECEIVED"),key(),true),200);assertFalse(receipt.has("explanation"));
  var owner=data(c.f().b().send("GET",root(c)+"/decision",null,null,false),200);assertEquals(owner,data(c.f().a().send("GET",authorResult(c),null,null,false),200));
  assertEquals(Set.of("outcome","explanation","decidedAt"),owner.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));assertFalse(owner.toString().contains("合成私有申诉理由"));
  assertEquals(404,c.f().b().send("GET",root(c).replace("/appeal",""),null,null,false).statusCode());assertEquals(404,c.f().b().send("HEAD",root(c).replace("/appeal",""),null,null,false).statusCode());
  assertEquals(404,r.send("GET",task(c),null,null,false).statusCode());assertEquals(404,r.send("HEAD",task(c),null,null,false).statusCode());
  assertEquals(404,r.send("POST",task(c)+"/claim",claimBody(),key(),true).statusCode());assertEquals(0,data(r.send("GET","/admin/review-appeal-tasks?scope=MINE",null,null,false),200).get("total").asInt());
  assertEquals(first,db.queryForObject("SELECT first_displayed_at FROM review_score_disclosures WHERE team_id=?",java.sql.Timestamp.class,c.f().source().team()));
  assertEquals("SUBMITTED",db.queryForObject("SELECT state FROM review_appeals WHERE id=?",String.class,c.id()));data(c.f().a().send("GET",authorResult(c).replace("/appeal-decision",""),null,null,false),200);
 }
 @Test void keepPreservesOriginalPredicateWithoutGrantingNewSharing()throws Exception{
  var c=submitted();var r=assigned(c);data(r.send("POST",command(c),body("KEEP_RULES"),key(),true),200);data(c.f().b().send("GET",root(c).replace("/appeal",""),null,null,false),200);
  db.update("UPDATE review_score_sharing SET allow_scores=0 WHERE team_id=?",c.f().source().team());assertEquals(404,c.f().b().send("GET",root(c).replace("/appeal",""),null,null,false).statusCode());assertEquals(404,r.send("GET",task(c),null,null,false).statusCode());
 }
 @Test void authorRegrantAndReviewAuthorizationCannotUndoHide()throws Exception{
  var c=submitted();var r=assigned(c);data(r.send("POST",command(c),body("HIDE_RECEIVED"),key(),true),200);
  String sharing=authorResult(c).replace("/appeal-decision","/score-sharing");
  for(int i=1;i<=2;i++)data(c.f().a().send("POST",sharing,Map.of("policyVersion","RECIPIENT_SCORES_V1","expectedVersion",i,"allowScores",i==2,"confirmed",true),key(),true),200);
  assertEquals(404,c.f().b().send("GET",root(c).replace("/appeal",""),null,null,false).statusCode());
  data(c.f().b().send("POST",own(c),grant(1,false),key(),true),200);assertEquals(409,c.f().b().send("POST",own(c),grant(2,true),key(),true).statusCode());
  data(c.f().b().send("GET",root(c)+"/decision",null,null,false),200);
 }
 @Test void replayOriginalReceiptDoesNotRewriteAndRechecksReviewer()throws Exception{
  var c=submitted();var r=assigned(c);String k=key();var b=body("KEEP_RULES");var receipt=data(r.send("POST",command(c),b,k,true),200);
  data(c.f().b().send("POST",own(c),grant(1,false),key(),true),200);assertEquals(receipt,data(r.send("POST",command(c),b,k,true),200));
  assertEquals(409,r.send("POST",command(c),body("HIDE_RECEIVED"),k,true).statusCode());assertEquals(409,r.send("POST",command(c),b,key(),true).statusCode());assertEquals(1,rows(c));
  db.update("DELETE FROM user_roles WHERE user_id=? AND role='MODERATOR'",r.user);assertEquals(401,r.send("POST",command(c),b,k,true).statusCode());
 }
 @Test void noGrantUnassignedSelfAndOtherPartiesCannotDecideOrReadResult()throws Exception{
  var c=submitted();var r=reviewer("MODERATOR");var other=reviewer("ADMIN");
  assertEquals(404,r.send("POST",command(c),body("KEEP_RULES"),key(),true).statusCode());var owner=c.f().b();authorize(c);data(r.send("POST",task(c)+"/claim",claimBody(),key(),true),200);
  assertEquals(404,other.send("POST",command(c),body("KEEP_RULES"),key(),true).statusCode());promote(owner,"ADMIN");assertEquals(404,owner.send("POST",command(c),body("KEEP_RULES"),key(),true).statusCode());
  data(owner.send("POST",own(c),grant(1,false),key(),true),200);assertEquals(404,r.send("POST",command(c),body("KEEP_RULES"),key(),true).statusCode());data(owner.send("POST",own(c),grant(2,true),key(),true),200);
  assertEquals(404,owner.send("GET",root(c)+"/decision",null,null,false).statusCode());data(r.send("POST",command(c),body("KEEP_RULES"),key(),true),200);
  assertEquals(404,other.send("GET",root(c)+"/decision",null,null,false).statusCode());assertEquals(404,r.send("GET",authorResult(c),null,null,false).statusCode());var guest=new Client();assertEquals(401,guest.send("GET",root(c)+"/decision",null,null,false).statusCode());
 }
 @Test void strictBodyUnicodeCsrfAndParameters()throws Exception{
  var c=submitted();var r=assigned(c);assertEquals(403,r.send("POST",command(c),body("KEEP_RULES"),key(),false).statusCode());
  for(Object note:List.of(1,""," \u3000","😀".repeat(1001))){var b=body("KEEP_RULES");b.put("explanation",note);assertEquals(400,r.send("POST",command(c),b,key(),true).statusCode());}
  // Send an escaped surrogate on the wire; UTF-8 encoding a raw Java surrogate would replace it with '?'.
  var raw=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/api/v1"+command(c)))
   .header("Content-Type","application/json").header("X-CSRF-TOKEN",r.csrf).header("Idempotency-Key",key())
   .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"policyVersion\":\"REVIEW_APPEAL_DECISION_V1\",\"outcome\":\"KEEP_RULES\",\"explanation\":\"\\uD800\",\"confirmed\":true}")).build();
  assertEquals(400,r.http.send(raw,java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
  var b=body("KEEP_RULES");b.put("confirmed","true");assertEquals(400,r.send("POST",command(c),b,key(),true).statusCode());b=body("KEEP_RULES");b.put("actor",r.user);assertEquals(400,r.send("POST",command(c),b,key(),true).statusCode());
  assertEquals(400,c.f().b().send("GET",root(c)+"/decision?actor=1",null,null,false).statusCode());
  b=body("KEEP_RULES");b.put("explanation","😀".repeat(1000));data(r.send("POST",command(c),b,key(),true),200);
 }
 @Test void auditAndReceiptFailureRollBackClosureAndVisibility()throws Exception{
  var c=submitted();var r=assigned(c);
  doThrow(new IllegalStateException("injected audit failure")).when(decisions).audit(anyString(),anyLong(),any(Instant.class));assertEquals(500,r.send("POST",command(c),body("HIDE_RECEIVED"),key(),true).statusCode());assertEquals(0,rows(c));reset(decisions);
  doThrow(new IllegalStateException("injected receipt failure")).when(decisions).remember(anyLong(),anyString(),anyString(),anyString());assertEquals(500,r.send("POST",command(c),body("HIDE_RECEIVED"),key(),true).statusCode());assertEquals(0,rows(c));reset(decisions);
  data(r.send("GET",task(c),null,null,false),200);data(c.f().b().send("GET",root(c).replace("/appeal",""),null,null,false),200);
 }
 @Test void concurrentSameAndDifferentKeysHaveOneImmutableDecision()throws Exception{
  for(boolean same:List.of(true,false)){var c=submitted();var r=assigned(c);String k=key();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
   try{var a=pool.submit(()->{start.await();return r.send("POST",command(c),body("KEEP_RULES"),k,true);});var b=pool.submit(()->{start.await();return r.send("POST",command(c),body(same?"KEEP_RULES":"HIDE_RECEIVED"),same?k:key(),true);});start.countDown();var x=a.get(30,TimeUnit.SECONDS);var y=b.get(30,TimeUnit.SECONDS);if(same)assertEquals(data(x,200),data(y,200));else assertEquals(List.of(200,409),java.util.stream.Stream.of(x.statusCode(),y.statusCode()).sorted().toList());}finally{pool.shutdownNow();}assertEquals(1,rows(c));
  }
 }
 @Test void decisionAndRevocationSerializeBothOrders()throws Exception{
  var c=submitted();var r=assigned(c);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
  doAnswer(inv->{db.update("INSERT INTO review_appeal_decision_audit(appeal_id,actor_id,recorded_at) VALUES(?,?,?)",inv.getArgument(0),inv.getArgument(1),java.sql.Timestamp.from(inv.getArgument(2)));entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return null;}).when(decisions).audit(eq(c.id()),anyLong(),any(Instant.class));
  try{var decision=pool.submit(()->r.send("POST",command(c),body("KEEP_RULES"),key(),true));assertTrue(entered.await(10,TimeUnit.SECONDS));var revoke=pool.submit(()->c.f().b().send("POST",own(c),grant(1,false),key(),true));Thread.sleep(200);assertFalse(revoke.isDone());release.countDown();data(decision.get(20,TimeUnit.SECONDS),200);data(revoke.get(20,TimeUnit.SECONDS),200);}finally{release.countDown();pool.shutdownNow();reset(decisions);}
  var next=submitted();var reviewer=assigned(next);var entered2=new CountDownLatch(1);var release2=new CountDownLatch(1);var pool2=Executors.newFixedThreadPool(2);
  doAnswer(inv->{db.update("INSERT INTO review_appeal_access_audit(appeal_id,actor_id,action,recorded_at) VALUES(?,?,?,?)",inv.getArgument(0),inv.getArgument(1),inv.getArgument(2),java.sql.Timestamp.from(inv.getArgument(3)));entered2.countDown();assertTrue(release2.await(10,TimeUnit.SECONDS));return null;}).when(access).audit(eq(next.id()),anyLong(),eq("REVOKE"),any(Instant.class));
  try{var revoke=pool2.submit(()->next.f().b().send("POST",own(next),grant(1,false),key(),true));assertTrue(entered2.await(10,TimeUnit.SECONDS));var decision=pool2.submit(()->reviewer.send("POST",command(next),body("KEEP_RULES"),key(),true));Thread.sleep(200);assertFalse(decision.isDone());release2.countDown();data(revoke.get(20,TimeUnit.SECONDS),200);assertEquals(404,decision.get(20,TimeUnit.SECONDS).statusCode());assertEquals(0,rows(next));}finally{release2.countDown();pool2.shutdownNow();reset(access);}
 }
 @Test void databaseAndOpenApiConstraintsAreExplicit()throws Exception{
  var c=submitted();var r=assigned(c);data(r.send("POST",command(c),body("KEEP_RULES"),key(),true),200);
  assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE review_appeal_decisions SET outcome='RESTORE' WHERE appeal_id=?",c.id()));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("DELETE FROM review_appeal_assignments WHERE appeal_id=?",c.id()));
  var response=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());var props=json.readTree(response.body()).get("components").get("schemas").get("ReviewAppealPartyDecision").get("properties");assertEquals(Set.of("outcome","explanation","decidedAt"),props.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
 }
}
