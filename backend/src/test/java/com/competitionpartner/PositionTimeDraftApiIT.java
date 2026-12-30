package com.competitionpartner;

import java.net.*;
import java.net.http.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.util.AopTestUtils;
import com.competitionpartner.modules.notification.service.NotificationService;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Synthetic SQL fixtures do not verify real competitions or human approval. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000","app.position-time-draft.reads-per-minute=1000"})
class PositionTimeDraftApiIT {
    String path(long team){return "/me/teams/"+team+"/position-time-draft";}
    Map<String,Object> rule(String mode,Number hours,boolean hard){var r=new LinkedHashMap<String,Object>();r.put("syncMode",mode);r.put("weeklyHours",hours);r.put("hardMinimum",hard);return r;}
    Map<String,Object> item(String code,String mode,Number hours,boolean hard){return Map.of("positionCode",code,"timeRequirement",rule(mode,hours,hard));}
    Map<String,Object> time(long version){return time(version,List.of(item("DEV","REQUIRED",2.5,true)));}
    Map<String,Object> time(long version,List<?> positions){return Map.of("expectedVersion",version,"positions",positions);}
    JsonNode view(Client c,long team)throws Exception{return data(c.send("GET",path(team),null,false,null));}
    JsonNode requirement(Client c,long team)throws Exception{return view(c,team).path("positions").get(0).get("timeRequirement");}
    JsonNode frozen(Client c,long team,long submission)throws Exception{return snapshot(c,team,submission).get("positions").get(0).get("timeRequirement");}
    int rows(long team){return db.queryForObject("SELECT COUNT(*) FROM team_position_time_drafts r JOIN team_positions p ON p.id=r.position_id WHERE p.team_id=?",Integer.class,team);}
    long position(long team){return db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,team);}
    @Test void newAndExistingRolesRemainUnknownWithoutInferringCaptainOrText()throws Exception{
        var c=account();long empty=create(c);assertEquals(0,view(c,empty).get("positions").size());
        var b=recruitmentBody();data(c.send("PUT",recruitment(empty),b,true,key()));
        db.update("INSERT INTO user_availability(user_id,weekday,start_minute,end_minute) VALUES(?,1,0,1440)",c.user);
        db.update("UPDATE team_positions SET requirements_text='每天两小时，同步合作' WHERE team_id=?",empty);
        assertEquals("UNKNOWN",requirement(c,empty).get("syncMode").asText());assertTrue(requirement(c,empty).get("weeklyHours").isNull());assertFalse(requirement(c,empty).get("hardMinimum").asBoolean());assertEquals(0,rows(empty));
    }
    @Test void savesThreeStatesAndBoundaryHoursThenExplicitlyClears()throws Exception{
        var c=account();long t=prepared(c);long v=2;
        for(var r:List.of(item("DEV","REQUIRED",0.25,true),item("DEV","REQUIRED",168,true),item("DEV","REQUIRED",null,false),item("DEV","NOT_REQUIRED",null,false),item("DEV","UNKNOWN",null,false))){
            data(c.send("PUT",path(t),time(v++,List.of(r)),true,key()));var expected=json.valueToTree(r.get("timeRequirement"));var actual=requirement(c,t);assertEquals(expected.get("syncMode"),actual.get("syncMode"));assertEquals(expected.get("hardMinimum"),actual.get("hardMinimum"));if(expected.get("weeklyHours").isNull())assertTrue(actual.get("weeklyHours").isNull());else assertEquals(expected.get("weeklyHours").asDouble(),actual.get("weeklyHours").asDouble());
        }assertEquals(0,rows(t));assertEquals(7,view(c,t).get("teamVersion").asLong());
    }
    @Test void allActiveCodesMustBePresentExactlyOnceAndCanonicalOrderIsCaseSensitive()throws Exception{
        var c=account();long t=prepared(c);var b=recruitmentBody();b.put("expectedVersion",2);b.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",1,"skills",List.of()),Map.of("code","a","title","艺术","targetCount",1,"skills",List.of()),Map.of("code","Z","title","设计","targetCount",1,"skills",List.of())));data(c.send("PUT",recruitment(t),b,true,key()));
        assertEquals(400,c.send("PUT",path(t),time(3),true,key()).statusCode());
        var list=List.of(item("a","REQUIRED",1,false),item("DEV","UNKNOWN",null,false),item("Z","NOT_REQUIRED",null,false));String k=key();var first=data(c.send("PUT",path(t),time(3,list),true,k));var reversed=new ArrayList<>(list);Collections.reverse(reversed);assertEquals(first,data(c.send("PUT",path(t),time(3,reversed),true,k)));assertEquals(2,rows(t));
    }
    @Test void invalidDecimalsMissingFieldsContradictionsAndForeignCodesWriteNothing()throws Exception{
        var c=account();long t=prepared(c);
        var bad=new ArrayList<Object>();
        for(Number n:List.of(0,0.1,1.01,168.25,new java.math.BigDecimal("2.000")))bad.add(time(2,List.of(item("DEV","REQUIRED",n,false))));
        for(String mode:List.of("UNKNOWN","NOT_REQUIRED")){bad.add(time(2,List.of(item("DEV",mode,1,false))));bad.add(time(2,List.of(item("DEV",mode,null,true))));}
        bad.add(time(2,List.of(item("DEV","REQUIRED",null,true))));bad.add(time(2,List.of(item("OTHER","UNKNOWN",null,false))));bad.add(time(2,List.of(item("DEV","UNKNOWN",null,false),item("DEV","UNKNOWN",null,false))));bad.add(time(2,List.of()));bad.add(time(2,Collections.nCopies(21,item("DEV","UNKNOWN",null,false))));
        bad.add(time(2,List.of(Map.of("positionCode","DEV","timeRequirement",Map.of("syncMode","UNKNOWN")))));
        bad.add(time(2,List.of(Map.of("positionCode","DEV","timeRequirement",Map.of("syncMode","BAD","hardMinimum",false)))));
        for(Object b:bad)assertEquals(400,c.send("PUT",path(t),b,true,key()).statusCode(),b.toString());assertEquals(0,rows(t));assertEquals(2,view(c,t).get("teamVersion").asLong());
    }
    @Test void guestAdministratorMemberAndCsrfCannotBypassCaptainAuthorization()throws Exception{
        var c=account();long t=prepared(c);var admin=account("ADMIN");var m=account();member(m,t);
        for(var other:List.of(admin,m)){assertEquals(404,other.send("GET",path(t),null,false,null).statusCode());assertEquals(404,other.send("PUT",path(t),time(2),true,key()).statusCode());}
        assertEquals(401,new Client().send("GET",path(t),null,false,null).statusCode());assertEquals(403,c.send("PUT",path(t),time(2),false,key()).statusCode());assertEquals(0,rows(t));
    }
    @Test void queryOverridesUnknownFieldsMalformedIdsKeysAndNestedFieldsAreRejected()throws Exception{
        var c=account();long t=prepared(c);var extra=new LinkedHashMap<>(time(2));extra.put("actorId",c.user);assertEquals(400,c.send("PUT",path(t),extra,true,key()).statusCode());
        for(String suffix:List.of("?userId=1","?page=1","?expectedVersion=2&expectedVersion=2"))assertEquals(400,c.send("GET",path(t)+suffix,null,false,null).statusCode());
        assertEquals(400,c.send("PUT",path(t)+"?admin=true",time(2),true,key()).statusCode());assertEquals(400,c.send("PUT",path(t),time(2),true,null).statusCode());assertEquals(400,c.send("PUT",path(t),time(2),true,"short").statusCode());
        for(String id:List.of("0","-1","1.2","9223372036854775808"))assertEquals(400,c.send("GET","/me/teams/"+id+"/position-time-draft",null,false,null).statusCode());
        var nested=rule("REQUIRED",2,false);nested.put("ownerId",c.user);assertEquals(400,c.send("PUT",path(t),time(2,List.of(Map.of("positionCode","DEV","timeRequirement",nested))),true,key()).statusCode());assertEquals(0,rows(t));
    }
    @Test void decimalCanonicalReplayHasOneEventAndNotificationAndRejectsChangedBody()throws Exception{
        var c=account();long t=prepared(c);String k=key();var first=data(c.send("PUT",path(t),time(2,List.of(item("DEV","REQUIRED",2,false))),true,k));int events=count("team_draft_events",t),notes=db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope);
        assertEquals(first,data(c.send("PUT",path(t),time(2,List.of(item("DEV","REQUIRED",new java.math.BigDecimal("2.00"),false))),true,k)));
        assertEquals(events,count("team_draft_events",t));assertEquals(notes,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope));assertEquals(409,c.send("PUT",path(t),time(2),true,k).statusCode());assertEquals(409,c.send("PUT",path(t),time(2),true,key()).statusCode());
    }
    @Test void successfulReplayDuringPendingDoesNotReopenDraft()throws Exception{
        var c=account();long t=prepared(c);String k=key();var first=data(c.send("PUT",path(t),time(2),true,k));submitAt(c,t,3);assertEquals(first,data(c.send("PUT",path(t),time(2),true,k)));assertEquals(409,c.send("PUT",path(t),time(4),true,key()).statusCode());assertEquals("PENDING",view(c,t).get("reviewStatus").asText());
    }
    @Test void sameKeyConcurrentSavesProduceOneWrite()throws Exception{race(false);}
    @Test void differentKeyConcurrentSavesHaveOneWinner()throws Exception{race(true);}
    void race(boolean different)throws Exception{
        var c=account();long t=prepared(c);String k=key();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return c.send("PUT",path(t),time(2),true,k).statusCode();});var b=pool.submit(()->{start.await();return c.send("PUT",path(t),time(2),true,different?key():k).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(different?List.of(200,409):List.of(200,200),codes);}
        finally{pool.shutdownNow();}assertEquals(3,view(c,t).get("teamVersion").asLong());assertEquals(1,rows(t));assertEquals(2,count("team_draft_events",t));
    }
    @Test void concurrentSaveAndSubmitCannotCopyPartialRequirements()throws Exception{
        var c=account();long t=prepared(c);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return c.send("PUT",path(t),time(2),true,key());});var b=pool.submit(()->{start.await();return c.send("POST",submissions(t),Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key());});start.countDown();var saved=a.get(20,TimeUnit.SECONDS);var sent=b.get(20,TimeUnit.SECONDS);var codes=new ArrayList<>(List.of(saved.statusCode(),sent.statusCode()));Collections.sort(codes);assertEquals(List.of(200,409),codes);if(sent.statusCode()==200)assertEquals("UNKNOWN",frozen(c,t,data(sent).get("id").asLong()).get("syncMode").asText());else assertEquals(requirement(c,t),frozen(c,t,submitAt(c,t,3).get("id").asLong()));}finally{pool.shutdownNow();}
    }
    @Test void recruitmentTagsAndScheduleKeepRulesButShareVersion()throws Exception{
        var c=account();long t=prepared(c);data(c.send("PUT",path(t),time(2),true,key()));var kept=requirement(c,t);var b=recruitmentBody();b.put("expectedVersion",3);data(c.send("PUT",recruitment(t),b,true,key()));data(c.send("PUT",matching(t),matchingBody(4,List.of("AWARD"),List.of()),true,key()));data(c.send("PUT","/me/teams/"+t+"/schedule-draft",Map.of("expectedVersion",5,"timeZone","Asia/Shanghai","availability",List.of()),true,key()));assertEquals(kept,requirement(c,t));assertEquals(409,c.send("PUT",path(t),time(5),true,key()).statusCode());data(c.send("PUT",path(t),time(6),true,key()));assertEquals("AWARD",tags(c,t).get("goals").get(0).asText());
    }
    @Test void notificationFailureRollsBackRowsVersionEventsAndReceiptThenSameKeyRetries()throws Exception{
        var c=account();long t=prepared(c);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled requirement notification fault")).doCallRealMethod().when(target).publishTeamDraft(c.user,scope,revision,t,3);String k=key();assertEquals(500,c.send("PUT",path(t),time(2),true,k).statusCode());assertEquals(0,rows(t));assertEquals(2,view(c,t).get("teamVersion").asLong());assertEquals(1,count("team_draft_events",t));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_POSITION_TIME_DRAFT_SAVE'",Integer.class,c.user));data(c.send("PUT",path(t),time(2),true,k));assertEquals(1,rows(t));
    }
    @Test void auditFailureRestoresExistingRuleAndAllowsSameKeyRetry()throws Exception{
        var c=account();long t=prepared(c);data(c.send("PUT",path(t),time(2),true,key()));var original=requirement(c,t);db.update("INSERT INTO team_draft_events(team_id,version,actor_id) VALUES(?,4,?)",t,c.user);String k=key();var next=time(3,List.of(item("DEV","UNKNOWN",null,false)));assertEquals(500,c.send("PUT",path(t),next,true,k).statusCode());assertEquals(original,requirement(c,t));assertEquals(3,view(c,t).get("teamVersion").asLong());db.update("DELETE FROM team_draft_events WHERE team_id=? AND version=4",t);data(c.send("PUT",path(t),next,true,k));assertEquals(0,rows(t));
    }
    @Test void submissionFailureRollsBackFrozenRulesAndSameKeyRetries()throws Exception{
        var c=account();long t=prepared(c);data(c.send("PUT",path(t),time(2),true,key()));NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled requirement snapshot fault")).doCallRealMethod().when(target).publishTeamSubmission(eq(c.user),eq(scope),eq(revision),eq(t),anyLong(),eq("PENDING"));String k=key();var b=Map.of("expectedVersion",3,"eligibilityAcknowledged",true);assertEquals(500,c.send("POST",submissions(t),b,true,k).statusCode());assertEquals(0,count("team_recruitment_submissions",t));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_submission_position_time_rules r JOIN team_positions p ON p.id=r.position_id WHERE p.team_id=?",Integer.class,t));assertEquals(requirement(c,t),frozen(c,t,data(c.send("POST",submissions(t),b,true,k)).get("id").asLong()));
    }
    @Test void concurrentReadNeverSeesUncommittedRuleOrMixedVersion()throws Exception{
        var c=account();long t=prepared(c);data(c.send("PUT",path(t),time(2),true,key()));var before=view(c,t);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(i->{entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("controlled latch expired");return i.callRealMethod();}).when(target).publishTeamDraft(c.user,scope,revision,t,4);Future<HttpResponse<String>> write=null;
        try{write=pool.submit(()->c.send("PUT",path(t),time(3,List.of(item("DEV","UNKNOWN",null,false))),true,key()));assertTrue(entered.await(10,TimeUnit.SECONDS));assertEquals(before,view(c,t));}finally{release.countDown();try{if(write!=null)assertEquals(200,write.get(20,TimeUnit.SECONDS).statusCode());}finally{pool.shutdownNow();}}assertEquals("UNKNOWN",requirement(c,t).get("syncMode").asText());
    }
    @Test void assignedReviewerOnlySeesFrozenRuleAndOldSnapshotsNeverBorrowDraft()throws Exception{
        var c=account();long t=prepared(c);long old=submitAt(c,t,2).get("id").asLong();data(c.send("POST",submissions(t)+"/"+old+"/withdraw",Map.of("expectedVersion",3,"reason","合成时间补充"),true,key()));data(c.send("PUT",path(t),time(4),true,key()));assertEquals("UNKNOWN",frozen(c,t,old).get("syncMode").asText());long fresh=submitAt(c,t,5).get("id").asLong();var reviewer=account("MODERATOR");var other=account("MODERATOR");String route="/admin/team-recruitment-submissions/"+fresh;data(reviewer.send("POST",route+"/claim",Map.of("expectedVersion",1),true,key()));assertEquals(requirement(c,t),data(reviewer.send("GET",route,null,false,null)).get("snapshot").get("positions").get(0).get("timeRequirement"));assertEquals(404,other.send("GET",route,null,false,null).statusCode());
    }
    @Test void approvedSnapshotIsImmutableAndPublicDtoDoesNotExposeNewPrivateFields()throws Exception{
        var c=account();long t=prepared(c);data(c.send("PUT",path(t),time(2),true,key()));var original=requirement(c,t);long id=submitAt(c,t,3).get("id").asLong();long v=approve(account("MODERATOR"),id).get("teamVersion").asLong();assertEquals(409,c.send("PUT",path(t),time(v),true,key()).statusCode());data(c.send("POST",recruitment(t)+"/revise",Map.of("expectedVersion",v),true,key()));data(c.send("PUT",path(t),time(v+1,List.of(item("DEV","NOT_REQUIRED",null,false))),true,key()));assertEquals(original,frozen(c,t,id));var publicView=data(new Client().send("GET","/teams/"+t,null,false,null));assertFalse(publicView.toString().contains("timeRequirement"));assertFalse(publicView.toString().contains("hardMinimum"));
    }
    @Test void archivedExpiredDissolvedAndMaxVersionRejectNewSaves()throws Exception{
        var c=account();long t=prepared(c);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);assertEquals(404,c.send("PUT",path(t),time(2),true,key()).statusCode());db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(1801));assertEquals(409,c.send("PUT",path(t),time(2),true,key()).statusCode());when(clock.instant()).thenReturn(NOW);db.update("UPDATE teams SET version=? WHERE id=?",Long.MAX_VALUE,t);assertEquals(409,c.send("PUT",path(t),time(Long.MAX_VALUE),true,key()).statusCode());db.update("UPDATE teams SET version=2 WHERE id=?",t);data(c.send("POST","/me/teams/"+t+"/dissolve",Map.of("expectedVersion",2,"reason","合成测试结束"),true,key()));assertEquals(409,c.send("PUT",path(t),time(3),true,key()).statusCode());assertEquals(0,rows(t));
    }
    @Test void captainChangeRevokesReadWriteAndOldSuccessfulReplay()throws Exception{
        var c=account();long t=prepared(c);String k=key();data(c.send("PUT",path(t),time(2),true,k));var next=account();member(next,t);db.update("UPDATE teams SET captain_id=? WHERE id=?",next.user,t);assertEquals(404,c.send("GET",path(t),null,false,null).statusCode());assertEquals(404,c.send("PUT",path(t),time(2),true,k).statusCode());data(next.send("PUT",path(t),time(3),true,key()));
    }
    @Test void databaseChecksForeignKeysAndSparseUnknownPreventInvalidRows()throws Exception{
        var c=account();long t=prepared(c),p=position(t);
        for(Object[] r:List.of(new Object[]{"UNKNOWN",null,false},new Object[]{"NOT_REQUIRED",1,false},new Object[]{"REQUIRED",null,true},new Object[]{"REQUIRED",0,false},new Object[]{"REQUIRED",1.1,false},new Object[]{"REQUIRED",169,false},new Object[]{"REQUIRED",1,2}))assertEquals(3819,assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_position_time_drafts(position_id,sync_mode,weekly_hours,hard_minimum) VALUES(?,?,?,?)",p,r[0],r[1],r[2])).getMostSpecificCause() instanceof SQLException sql?sql.getErrorCode():-1);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("INSERT INTO team_position_time_drafts VALUES(9223372036854775807,'NOT_REQUIRED',NULL,FALSE)"));data(c.send("PUT",path(t),time(2),true,key()));long id=submitAt(c,t,3).get("id").asLong();assertEquals(3819,assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_submission_position_time_rules SET weekly_hours=1.1 WHERE submission_id=?",id)).getMostSpecificCause() instanceof SQLException sql?sql.getErrorCode():-1);assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("INSERT INTO team_submission_position_time_rules VALUES(?,9223372036854775807,'NOT_REQUIRED',NULL,FALSE)",id));
    }
    @Test void strictMatchingHoursDoNotPreventCurrentApplicationAndJoiningWithoutAvailability()throws Exception{
        var c=account();long t=prepared(c);data(c.send("PUT",path(t),time(2,List.of(item("DEV","REQUIRED",168,true))),true,key()));long id=submitAt(c,t,3).get("id").asLong();approve(account("MODERATOR"),id);var applicant=account();var published=data(new Client().send("GET","/teams/"+t,null,false,null));long version=snapshot(c,t,id).get("submittedVersion").asLong();
        var request=data(applicant.send("POST","/teams/"+t+"/applications",Map.of("expectedRecruitmentVersion",version,"positionCode","DEV","message","合成申请，未填写时间","eligibilityAcknowledged",true),true,key())).get("id").asLong();
        data(c.send("POST","/me/teams/"+t+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成审批","eligibilityAcknowledged",true),true,key()));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,t));
    }
    @Test void privateReadIsNoStoreAndThereIsNoPublicAlias()throws Exception{
        var c=account();long t=prepared(c);var response=c.send("GET",path(t),null,false,null);assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));assertEquals(404,c.send("GET","/teams/"+t+"/position-time-draft",null,false,null).statusCode());
    }
    @Test void ordinaryRecruitmentTagsAndScheduleSavesPreserveRulesAndShareVersion()throws Exception{
        var c=account();long t=prepared(c);data(c.send("PUT",path(t),time(2),true,key()));var original=requirement(c,t);var b=recruitmentBody();b.put("expectedVersion",3);data(c.send("PUT",recruitment(t),b,true,key()));data(c.send("PUT",matching(t),matchingBody(4,List.of("AWARD"),List.of()),true,key()));data(c.send("PUT","/me/teams/"+t+"/schedule-draft",Map.of("expectedVersion",5,"timeZone","Asia/Shanghai","availability",List.of()),true,key()));assertEquals(original,requirement(c,t));assertEquals(409,c.send("PUT",path(t),time(5),true,key()).statusCode());data(c.send("PUT",path(t),time(6),true,key()));assertEquals("AWARD",tags(c,t).get("goals").get(0).asText());
    }
    Map<String,Object> twoRoles(long version){var b=recruitmentBody();b.put("expectedVersion",version);b.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",1,"skills",List.of()),Map.of("code","DESIGN","title","设计","targetCount",2,"skills",List.of())));return b;}
    Map<String,Object> omitDesign(long version){var b=recruitmentBody();b.put("expectedVersion",version);b.put("omittedPositionCodes",List.of("DESIGN"));return b;}
    @Test void omittedRestoredAndRetiredRolesPreserveStableRulesWithoutCopyingIntoNewRoles()throws Exception{
        var c=account();long t=prepared(c);data(c.send("PUT",recruitment(t),twoRoles(2),true,key()));var rules=List.of(item("DEV","UNKNOWN",null,false),item("DESIGN","REQUIRED",2,true));data(c.send("PUT",path(t),time(3,rules),true,key()));long p=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DESIGN'",Long.class,t);long old=submitAt(c,t,4).get("id").asLong();long v=approve(account("MODERATOR"),old).get("teamVersion").asLong();data(c.send("POST",recruitment(t)+"/revise",Map.of("expectedVersion",v),true,key()));data(c.send("PUT",recruitment(t),omitDesign(v+1),true,key()));assertEquals(1,view(c,t).get("positions").size());assertEquals(400,c.send("PUT",path(t),time(v+2,rules),true,key()).statusCode());
        data(c.send("PUT",recruitment(t),twoRoles(v+2),true,key()));assertEquals(p,db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DESIGN'",Long.class,t));assertEquals(2,view(c,t).get("positions").get(0).get("timeRequirement").get("weeklyHours").asInt());
        data(c.send("PUT",recruitment(t),omitDesign(v+3),true,key()));long fresh=submitAt(c,t,v+4).get("id").asLong();long approved=approve(account("MODERATOR"),fresh).get("teamVersion").asLong();assertNotNull(db.queryForObject("SELECT retired_at FROM team_positions WHERE id=?",Timestamp.class,p));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_position_time_drafts WHERE position_id=?",Integer.class,p));assertEquals(1,snapshot(c,t,fresh).get("positions").size());assertEquals(2,snapshot(c,t,old).get("positions").size());
        data(c.send("POST",recruitment(t)+"/revise",Map.of("expectedVersion",approved),true,key()));assertEquals(400,c.send("PUT",recruitment(t),twoRoles(approved+1),true,key()).statusCode());var replacement=twoRoles(approved+1);replacement.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",1,"skills",List.of()),Map.of("code","DESIGN_NEW","title","设计新岗","targetCount",2,"skills",List.of())));data(c.send("PUT",recruitment(t),replacement,true,key()));assertEquals("UNKNOWN",view(c,t).get("positions").get(0).get("timeRequirement").get("syncMode").asText());
    }
    @Test void openApiDocumentsNullableHoursModesSnapshotAndRequiredIdempotencyKey()throws Exception{
        var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());var api=json.readTree(response.body());var route=api.path("paths").path("/api/v1/me/teams/{id}/position-time-draft");assertTrue(route.has("get"));assertTrue(route.has("put"));boolean required=false;for(var p:route.path("put").path("parameters"))if(p.path("name").asText().equals("Idempotency-Key"))required=p.path("required").asBoolean();assertTrue(required);var schema=api.path("components").path("schemas");var props=schema.path("PositionTimeRequirement").path("properties");assertTrue(props.path("weeklyHours").path("type").toString().contains("null"));assertTrue(props.path("weeklyHours").path("type").toString().contains("number"));assertFalse(props.path("weeklyHours").path("type").toString().contains("string"));assertEquals(0.25,props.path("weeklyHours").path("multipleOf").asDouble());assertEquals(3,props.path("syncMode").path("enum").size());assertTrue(schema.path("RecruitmentSnapshotPosition").path("properties").has("timeRequirement"));
    }
    String matching(long team){return "/me/teams/"+team+"/matching-draft";}
    String recruitment(long team){return "/me/teams/"+team+"/recruitment-draft";}
    String submissions(long team){return "/me/teams/"+team+"/recruitment-submissions";}
    Map<String,Object> recruitmentBody(){return new LinkedHashMap<>(Map.of("expectedVersion",1,"content",body(),"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(Map.of("code","DEV","title","开发","targetCount",3,"skills",List.of()))));}
    long prepared(Client c)throws Exception{long team=create(c);data(c.send("PUT",recruitment(team),recruitmentBody(),true,key()));return team;}
    Map<String,Object> matchingBody(long version,List<String> goals,List<String> preferences){return Map.of("expectedVersion",version,"goals",goals,"cooperationPreferences",preferences);}
    JsonNode tags(Client c,long team)throws Exception{return data(c.send("GET",matching(team),null,false,null)).get("matching");}
    JsonNode submitAt(Client c,long team,long version)throws Exception{return data(c.send("POST",submissions(team),Map.of("expectedVersion",version,"eligibilityAcknowledged",true),true,key()));}
    JsonNode snapshot(Client c,long team,long id)throws Exception{return data(c.send("GET",submissions(team)+"/"+id,null,false,null));}
    int count(String table,long team){return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE team_id=?",Integer.class,team);}
    long member(Client user,long team){long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,team);long member=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at,position_id) VALUES(?,?,?,'MEMBER',?,?)",team,scope,user.user,Timestamp.from(NOW),position);db.update("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) VALUES(?,?,?,?)",scope,user.user,team,member);return member;}
    JsonNode approve(Client reviewer,long id)throws Exception{data(reviewer.send("POST","/admin/team-recruitment-submissions/"+id+"/claim",Map.of("expectedVersion",1),true,key()));return data(reviewer.send("POST","/admin/team-recruitment-submissions/"+id+"/approve",Map.of("expectedVersion",2,"reason","自动化独立审核夹具，非人工核验","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key()));}
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notifications;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    long series,event,scope,revision;
    static final Instant NOW=Instant.parse("2026-11-11T10:00:00Z");
    static final String PASSWORD="Team-test-isolated-passphrase-42";
    class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        String csrf;long user;
        HttpResponse<String> send(String method,String path,Object body,boolean token,String key) throws Exception {
            var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(20));
            if(token && csrf!=null)req.header("X-CSRF-TOKEN",csrf);if(key!=null)req.header("Idempotency-Key",key);
            if(body!=null)req.header("Content-Type","application/json");
            return http.send(req.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        void token() throws Exception {csrf=data(send("GET","/auth/csrf",null,false,null)).get("token").asText();}
    }
    JsonNode data(HttpResponse<String> response){assertTrue(response.statusCode()==200 || response.statusCode()==201,response.body());return json.readTree(response.body()).get("data");}
    String key(){return UUID.randomUUID().toString();}
    Client account(String... roles) throws Exception {
        var c=new Client();c.token();String email="position-time-"+key()+"@example.invalid";
        c.user=Long.parseLong(data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化岗位时间测试","ageBand","ADULT"),true,null)).get("id").asText());users.add(c.user);
        for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);
        data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true,null));c.token();return c;
    }
    long insert(String sql,Object... args){var holder=new GeneratedKeyHolder();db.update(c->{var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);return p;},holder);return holder.getKey().longValue();}
    @BeforeEach void fixture() throws Exception {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));
        assertTrue(db.queryForObject("SELECT VERSION()",String.class).startsWith("8."));
        when(clock.instant()).thenReturn(NOW);when(clock.millis()).thenReturn(NOW.toEpochMilli());when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        var owner=account();
        series=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,?,'自动化夹具，非主办方')",owner.user,"团队测试-"+key());
        event=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'test','非真实届次')",series,owner.user);
        scope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,owner.user);
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化团队赛事（非真实）','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,owner.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);
    }
    @AfterEach void cleanup(){
        if(scope!=0){db.update("UPDATE teams SET approved_submission_id=NULL,recruitment_edit_base_id=NULL WHERE scope_id=?",scope);String teams="SELECT id FROM teams WHERE scope_id="+scope;
            db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions s ON s.id=e.submission_id WHERE s.scope_id=?",scope);
            db.update("DELETE FROM team_position_events WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM notifications WHERE scope_id=?",scope);db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);
            db.update("DELETE e FROM team_request_events e JOIN team_requests r ON r.id=e.request_id WHERE r.scope_id=?",scope);db.update("DELETE p FROM pending_team_requests p JOIN team_requests r ON r.id=p.request_id WHERE r.scope_id=?",scope);db.update("DELETE FROM team_requests WHERE scope_id=?",scope);
            db.update("DELETE FROM team_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);
            db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.team_id IN ("+teams+")");db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_recruitment_submissions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_draft_events WHERE team_id IN ("+teams+")");db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+teams+")");db.update("DELETE FROM team_positions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_revisions WHERE team_id IN ("+teams+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
            db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);db.update("DELETE FROM competition_scopes WHERE id=?",scope);db.update("DELETE FROM competition_events WHERE id=?",event);db.update("DELETE FROM competition_series WHERE id=?",series);
        }
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}
}
