package com.competitionpartner;

import com.competitionpartner.modules.notification.mapper.NotificationMapper;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.review.mapper.ReviewAppealDecisionMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "app.private-reviews.enabled=true","app.review-score-sharing.enabled=true","app.review-disclosure.enabled=true",
 "app.review-appeals.enabled=true","app.review-appeal-access.enabled=true","app.review-appeal-decisions.enabled=true",
 "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
 "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewAppealNotificationApiIT extends ReviewAppealAccessTestSupport {
 @MockitoSpyBean NotificationMapper notices;
 @MockitoSpyBean ReviewAppealDecisionMapper decisions;
 @Autowired NotificationService notificationService;
 @AfterEach void resetNotificationSpies(){reset(notices,decisions);}
 Map<String,Object> decision(String outcome){return Map.of("policyVersion","REVIEW_APPEAL_DECISION_V1","outcome",outcome,"explanation","合成双方可见说明：不复制到通知","confirmed",true);}
 String endpoint(Case c){return task(c)+"/decision";}
 Client assigned(Case c)throws Exception{
  authorize(c);var actor=reviewer("MODERATOR");data(actor.send("POST",task(c)+"/claim",claimBody(),key(),true),200);return actor;
 }
 long count(Case c){return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE review_appeal_id=?",Long.class,c.id());}
 tools.jackson.databind.JsonNode notification(Client user)throws Exception{
  return data(user.send("GET","/notifications",null,null,false),200).get("items").get(0);
 }
 void assertRolledBack(Case c)throws Exception{
  assertEquals(0,count(c));
  for(String table:List.of("review_appeal_decisions","review_appeal_decision_commands","review_appeal_decision_audit"))
   assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE appeal_id=?",Long.class,c.id()));
  data(c.f().b().send("GET",root(c).replace("/appeal",""),null,null,false),200);
 }

 @Test void headerCountIsOnlyTheSignedInUsersNumberAndTracksReads()throws Exception{
  String path="/notifications/unread-count";
  assertEquals(401,new Client().send("GET",path,null,null,false).statusCode());
  var c=submitted();var actor=assigned(c);
  var owner=c.f().b();
  assertEquals(400,actor.send("GET",path+"?recipient="+owner.user,null,null,false).statusCode());
  data(actor.send("POST",endpoint(c),decision("KEEP_RULES"),key(),true),200);
  var count=data(owner.send("GET",path,null,null,false),200);
  assertTrue(count.isIntegralNumber());
  assertEquals(1,count.asInt());
  assertEquals(0,data(actor.send("GET",path,null,null,false),200).asInt());
  var notice=notification(owner);
  data(owner.send("PUT","/notifications/"+notice.get("id").asText()+"/read",null,null,true),200);
  assertEquals(0,data(owner.send("GET",path,null,null,false),200).asInt());
  assertEquals(1,data(c.f().a().send("GET",path,null,null,false),200).asInt());
 }

 @Test void bothOutcomesNotifyExactlyBothPartiesWithGenericCopyAndFixedDirection()throws Exception{
  for(String outcome:List.of("KEEP_RULES","HIDE_RECEIVED")){
   var c=submitted();var actor=assigned(c);var other=account();
   var first=db.queryForObject("SELECT first_displayed_at FROM review_score_disclosures WHERE team_id=?",java.sql.Timestamp.class,c.f().source().team());
   data(actor.send("POST",endpoint(c),decision(outcome),key(),true),200);
   var owner=notification(c.f().b());var author=notification(c.f().a());
   assertEquals(2,count(c));
   assertEquals("/account/teams/"+c.f().source().team()+"/received-reviews/"+c.f().a().user+"/appeal/decision",owner.get("targetPath").asText());
   assertEquals("/account/teams/"+c.f().source().team()+"/reviews/"+c.f().b().user+"/appeal-decision",author.get("targetPath").asText());
   for(var n:List.of(owner,author)){
    assertEquals(Set.of("id","kind","title","body","targetPath","readAt","createdAt"),n.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
    assertEquals("REVIEW_APPEAL_DECIDED",n.get("kind").asText());assertEquals("合作评价申诉处理结果已更新",n.get("title").asText());
    assertEquals("一份与你有关的合作评价申诉已结案。请主动查看处理结果；通知不包含评分、申诉理由或处理说明，也不代表官方认定。",n.get("body").asText());
    assertTrue(n.get("readAt").isNull());assertFalse(n.toString().contains("合成双方可见说明"));assertFalse(n.toString().contains("合成私有申诉理由"));
    assertFalse(n.toString().contains(outcome));assertFalse(n.toString().contains(c.id()));
   }
   for(var p:List.of(other,actor))assertEquals(0,data(p.send("GET","/notifications",null,null,false),200).get("total").asInt());
   data(c.f().b().send("GET",root(c)+"/decision",null,null,false),200);
   assertEquals(first,db.queryForObject("SELECT first_displayed_at FROM review_score_disclosures WHERE team_id=?",java.sql.Timestamp.class,c.f().source().team()));
  }
 }

 @Test void replayDoesNotDuplicateResetReadStateOrBackfillMissingHistory()throws Exception{
  var c=submitted();var actor=assigned(c);String k=key();var body=decision("KEEP_RULES");
  var receipt=data(actor.send("POST",endpoint(c),body,k,true),200);var n=notification(c.f().b());String read="/notifications/"+n.get("id").asText()+"/read";
  assertEquals(403,c.f().b().send("PUT",read,null,null,false).statusCode());
  var other=account();assertEquals(404,other.send("PUT",read,null,null,true).statusCode());
  assertEquals(401,new Client().send("GET","/notifications",null,null,false).statusCode());
  var readReceipt=data(c.f().b().send("PUT",read,null,null,true),200);assertEquals(readReceipt,data(c.f().b().send("PUT",read,null,null,true),200));
  assertEquals(receipt,data(actor.send("POST",endpoint(c),body,k,true),200));assertEquals(2,count(c));
  assertEquals(readReceipt.get("readAt"),notification(c.f().b()).get("readAt"));
  db.update("DELETE FROM notifications WHERE review_appeal_id=? AND recipient_id=?",c.id(),c.f().b().user);
  assertEquals(receipt,data(actor.send("POST",endpoint(c),body,k,true),200));assertEquals(1,count(c));
 }

 @Test void secondDeliveryFailureRollsBackFirstNoticeAndEntireDecision()throws Exception{
  var c=submitted();var actor=assigned(c);String k=key();
  doThrow(new IllegalStateException("synthetic second notification failure")).when(notices).insertReviewAppealDecision(c.f().a().user,c.id(),false);
  assertEquals(500,actor.send("POST",endpoint(c),decision("HIDE_RECEIVED"),k,true).statusCode());reset(notices);
  assertRolledBack(c);data(actor.send("GET",task(c),null,null,false),200);
  data(actor.send("POST",endpoint(c),decision("HIDE_RECEIVED"),k,true),200);assertEquals(2,count(c));
 }

 @Test void receiptFailureAfterBothNoticesRollsBackEverything()throws Exception{
  var c=submitted();var actor=assigned(c);String k=key();
  doThrow(new IllegalStateException("synthetic receipt failure after notices")).when(decisions).remember(anyLong(),anyString(),anyString(),anyString());
  assertEquals(500,actor.send("POST",endpoint(c),decision("HIDE_RECEIVED"),k,true).statusCode());reset(decisions);
  assertRolledBack(c);data(actor.send("POST",endpoint(c),decision("KEEP_RULES"),k,true),200);assertEquals(2,count(c));
 }

 @Test void zeroRowPartyProjectionCannotSilentlyDropOneNotice()throws Exception{
  var c=submitted();var actor=assigned(c);String k=key();
  doReturn(0).when(notices).insertReviewAppealDecision(c.f().a().user,c.id(),false);
  assertEquals(500,actor.send("POST",endpoint(c),decision("KEEP_RULES"),k,true).statusCode());reset(notices);
  assertRolledBack(c);data(actor.send("POST",endpoint(c),decision("KEEP_RULES"),k,true),200);assertEquals(2,count(c));
 }

 @Test void refusedOrUnconfirmedDecisionNeverNotifies()throws Exception{
  var c=submitted();var actor=reviewer("MODERATOR");
  assertEquals(404,actor.send("POST",endpoint(c),decision("KEEP_RULES"),key(),true).statusCode());assertEquals(0,count(c));
  authorize(c);data(actor.send("POST",task(c)+"/claim",claimBody(),key(),true),200);
  assertEquals(403,actor.send("POST",endpoint(c),decision("KEEP_RULES"),key(),false).statusCode());
  var unconfirmed=new LinkedHashMap<>(decision("KEEP_RULES"));unconfirmed.put("confirmed",false);
  assertEquals(400,actor.send("POST",endpoint(c),unconfirmed,key(),true).statusCode());
  data(c.f().b().send("POST",own(c),grant(1,false),key(),true),200);
  assertEquals(404,actor.send("POST",endpoint(c),decision("KEEP_RULES"),key(),true).statusCode());assertRolledBack(c);
 }

 @Test void concurrentSameAndDifferentKeysProduceOneNoticePerParty()throws Exception{
  for(boolean same:List.of(true,false)){
   var c=submitted();var actor=assigned(c);String k=key();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
   try{
    var a=pool.submit(()->{start.await();return actor.send("POST",endpoint(c),decision("KEEP_RULES"),k,true);});
    var b=pool.submit(()->{start.await();return actor.send("POST",endpoint(c),decision(same?"KEEP_RULES":"HIDE_RECEIVED"),same?k:key(),true);});
    start.countDown();var x=a.get(30,TimeUnit.SECONDS);var y=b.get(30,TimeUnit.SECONDS);
    if(same)assertEquals(data(x,200),data(y,200));else assertEquals(List.of(200,409),java.util.stream.Stream.of(x.statusCode(),y.statusCode()).sorted().toList());
   }finally{pool.shutdownNow();}
   assertEquals(2,count(c));
   assertEquals(Set.of(c.f().a().user,c.f().b().user),new HashSet<>(db.queryForList("SELECT recipient_id FROM notifications WHERE review_appeal_id=?",Long.class,c.id())));
  }
 }

 @Test void databaseContextUniqueDecisionAndPartyProjectionGuards()throws Exception{
  var c=submitted();var actor=assigned(c);data(actor.send("POST",endpoint(c),decision("KEEP_RULES"),key(),true),200);var other=account();
  assertEquals(0,notices.insertReviewAppealDecision(other.user,c.id(),true));assertEquals(0,notices.insertReviewAppealDecision(c.f().a().user,c.id(),true));
  assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE notifications SET kind='SUBMITTED' WHERE review_appeal_id=?",c.id()));
  assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE notifications SET scope_id=?,revision_id=? WHERE review_appeal_id=?",c.f().source().scope(),c.f().source().revision(),c.id()));
  assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE notifications SET review_appeal_id=? WHERE review_appeal_id=?",UUID.randomUUID().toString(),c.id()));
  assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO notifications(recipient_id,event_key,kind,review_appeal_id,title,body,target_path) VALUES(?,'synthetic-different-event','REVIEW_APPEAL_DECIDED',?,'synthetic','synthetic','/notifications')",c.f().a().user,c.id()));
  assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO notifications(recipient_id,event_key,kind,scope_id,revision_id,title,body,target_path) VALUES(?,'synthetic-no-appeal','REVIEW_APPEAL_DECIDED',?,?,'synthetic','synthetic','/notifications')",other.user,c.f().source().scope(),c.f().source().revision()));
  assertEquals(2,count(c));
 }

 @Test void publisherCannotRunOutsideOriginalTransaction()throws Exception{
  var c=submitted();
  assertThrows(IllegalTransactionStateException.class,()->notificationService.publishReviewAppealDecision(c.id(),c.f().a().user,c.f().b().user));
  assertEquals(0,count(c));
 }

 @Test void oppositePartiesAcrossScopesLockAccountsBeforeEitherNoticeWrite()throws Exception{
  var first=submitted();var a=first.f().b();var b=first.f().a();var s=source(a,"TECHNOLOGY",false);
  var now=java.time.Instant.now();var start=now.minus(java.time.Duration.ofDays(12));var end=now.minus(java.time.Duration.ofDays(3));
  db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",java.sql.Timestamp.from(start),s.team());
  long secondMembership=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(?,?,?,'MEMBER',?)",s.team(),s.scope(),b.user,java.sql.Timestamp.from(start));
  db.update("UPDATE competition_revisions SET ends_at=? WHERE id=?",java.sql.Timestamp.from(end),s.revision());
  var second=submitted(new Fixture(a,b,s,secondMembership,start,end));var r1=assigned(first);var r2=assigned(second);
  var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var secondAudited=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
  doAnswer(inv->{
   String id=inv.getArgument(0);db.update("INSERT INTO review_appeal_decision_audit(appeal_id,actor_id,recorded_at) VALUES(?,?,?)",id,inv.getArgument(1),java.sql.Timestamp.from(inv.getArgument(2)));
   if(id.equals(first.id())){entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));}
   if(id.equals(second.id()))secondAudited.countDown();return null;
  }).when(decisions).audit(anyString(),anyLong(),any(java.time.Instant.class));
  try{
   var x=pool.submit(()->r1.send("POST",endpoint(first),decision("KEEP_RULES"),key(),true));assertTrue(entered.await(10,TimeUnit.SECONDS));
   var y=pool.submit(()->r2.send("POST",endpoint(second),decision("HIDE_RECEIVED"),key(),true));
   assertFalse(secondAudited.await(500,TimeUnit.MILLISECONDS));release.countDown();data(x.get(30,TimeUnit.SECONDS),200);data(y.get(30,TimeUnit.SECONDS),200);
   assertEquals(2,count(first));assertEquals(2,count(second));
  }finally{release.countDown();pool.shutdownNow();reset(decisions);}
 }

 @Test void authorLockDoesNotAddNewAccountEligibilityRequirement()throws Exception{
  var c=submitted();var actor=assigned(c);db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.f().a().user);
  data(actor.send("POST",endpoint(c),decision("KEEP_RULES"),key(),true),200);assertEquals(2,count(c));
  data(c.f().b().send("GET",root(c)+"/decision",null,null,false),200);
  assertEquals(401,c.f().a().send("GET","/notifications",null,null,false).statusCode());
 }
}
