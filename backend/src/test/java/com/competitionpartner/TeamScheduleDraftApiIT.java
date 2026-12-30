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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class TeamScheduleDraftApiIT {
    @Test void openApiAllowsUnknownTimezoneAndDocumentsBothDraftOperations()throws Exception {
        var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());var api=json.readTree(response.body());
        var route=api.path("paths").path("/api/v1/me/teams/{id}/schedule-draft");assertTrue(route.has("get"));assertTrue(route.has("put"));
        var types=api.path("components").path("schemas").path("TeamSchedule").path("properties").path("timeZone").path("type");
        assertTrue(types.isArray(),"Unknown timezone must be explicitly nullable in OpenAPI 3.1");
        assertTrue(json.convertValue(types,List.class).contains("null"));
    }
    String schedulePath(long team){return "/me/teams/"+team+"/schedule-draft";}
    Map<String,Object> slot(int day,int start,int end){return new LinkedHashMap<>(Map.of("weekday",day,"startMinute",start,"endMinute",end));}
    Map<String,Object> scheduleBody(long version){return scheduleBody(version,"Asia/Shanghai",List.of(slot(1,60,120),slot(7,1380,1440)));}
    Map<String,Object> scheduleBody(long version,String zone,List<?> slots){return new LinkedHashMap<>(Map.of("expectedVersion",version,"timeZone",zone,"availability",slots));}
    JsonNode schedule(Client c,long team)throws Exception{return data(c.send("GET",schedulePath(team),null,false,null)).get("schedule");}

    @Test void defaultIsUnknownAndDoesNotCopyCaptainPrivateAvailabilityOrFreeText()throws Exception {
        var c=account();long team=prepared(c);db.update("INSERT INTO user_availability(user_id,weekday,start_minute,end_minute) VALUES(?,1,0,1440)",c.user);
        db.update("UPDATE team_revisions SET goal='每天晚上有空，非结构化描述' WHERE team_id=?",team);
        var view=schedule(c,team);assertTrue(view.get("timeZone").isNull());assertEquals(0,view.get("availability").size());
        assertEquals(0,count("team_schedule_drafts",team));assertEquals(2,data(c.send("GET",schedulePath(team),null,false,null)).get("teamVersion").asLong());
    }
    @Test void savesCanonicalDatesAndMinutesThenExplicitlyClearsSlotsWithoutChangingOtherDrafts()throws Exception {
        var c=account();long team=prepared(c);var before=data(c.send("GET",recruitment(team),null,false,null));
        var dated=slot(7,1380,1440);dated.put("validFrom","2026-11-15");dated.put("validTo","2026-11-22");
        data(c.send("PUT",schedulePath(team),scheduleBody(2,"America/New_York",List.of(dated,slot(1,0,60))),true,key()));
        var current=schedule(c,team);assertEquals("America/New_York",current.get("timeZone").asText());assertEquals(1,current.get("availability").get(0).get("weekday").asInt());assertEquals("2026-11-22",current.get("availability").get(1).get("validTo").asText());
        var after=data(c.send("GET",recruitment(team),null,false,null));assertEquals(before.get("positions"),after.get("positions"));assertEquals(before.get("team").get("goal"),after.get("team").get("goal"));
        data(c.send("PUT",schedulePath(team),scheduleBody(3,"Asia/Shanghai",List.of()),true,key()));assertEquals(0,schedule(c,team).get("availability").size());assertEquals("Asia/Shanghai",schedule(c,team).get("timeZone").asText());assertEquals(4,data(c.send("GET",schedulePath(team),null,false,null)).get("teamVersion").asLong());
    }
    @Test void oldRecruitmentAndTagSavesPreserveScheduleAndShareVersion()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",schedulePath(team),scheduleBody(2),true,key()));var kept=schedule(c,team);
        var old=recruitmentBody();old.put("expectedVersion",2);assertEquals(409,c.send("PUT",recruitment(team),old,true,key()).statusCode());old.put("expectedVersion",3);data(c.send("PUT",recruitment(team),old,true,key()));
        data(c.send("PUT",matching(team),matchingBody(4,List.of("AWARD"),List.of()),true,key()));assertEquals(kept,schedule(c,team));
        assertEquals(409,c.send("PUT",schedulePath(team),scheduleBody(4),true,key()).statusCode());data(c.send("PUT",schedulePath(team),scheduleBody(5),true,key()));assertEquals("AWARD",tags(c,team).get("goals").get(0).asText());
    }
    @Test void guestOtherAdministratorAndActualMemberHaveNoCaptainBypassAndCsrfIsRequired()throws Exception {
        var c=account();long team=prepared(c);var admin=account("ADMIN");var ordinary=account();member(ordinary,team);
        for(var other:List.of(admin,ordinary)){assertEquals(404,other.send("GET",schedulePath(team),null,false,null).statusCode());assertEquals(404,other.send("PUT",schedulePath(team),scheduleBody(2),true,key()).statusCode());}
        assertEquals(401,new Client().send("GET",schedulePath(team),null,false,null).statusCode());assertEquals(403,c.send("PUT",schedulePath(team),scheduleBody(2),false,key()).statusCode());
    }
    @Test void strictBodyQueryIdsAndKeysRejectOverridesWithoutAnyWrite()throws Exception {
        var c=account();long team=prepared(c);var extra=scheduleBody(2);extra.put("actorId",c.user);assertEquals(400,c.send("PUT",schedulePath(team),extra,true,key()).statusCode());
        for(String query:List.of("?userId=1","?page=1","?expectedVersion=2&expectedVersion=2"))assertEquals(400,c.send("GET",schedulePath(team)+query,null,false,null).statusCode());
        assertEquals(400,c.send("PUT",schedulePath(team)+"?role=ADMIN",scheduleBody(2),true,key()).statusCode());assertEquals(400,c.send("PUT",schedulePath(team),scheduleBody(2),true,null).statusCode());
        for(String id:List.of("0","-1","1.5","9223372036854775808"))assertEquals(400,c.send("GET","/me/teams/"+id+"/schedule-draft",null,false,null).statusCode());
        var nested=slot(1,0,60);nested.put("owner",c.user);assertEquals(400,c.send("PUT",schedulePath(team),scheduleBody(2,"Asia/Shanghai",List.of(nested)),true,key()).statusCode());assertEquals(0,count("team_schedule_drafts",team));
    }
    @Test void invalidTimezoneNullFractionalOvernightDatesDuplicatesAndOversizeAreAtomic()throws Exception {
        var c=account();long team=prepared(c);
        for(var body:List.of(scheduleBody(2,"+08:00",List.of()),scheduleBody(2,"Bad/Zone",List.of()),scheduleBody(2,"Asia/Shanghai",List.of(slot(1,1380,60))),scheduleBody(2,"Asia/Shanghai",List.of(slot(1,0,60),slot(1,30,90))),scheduleBody(2,"Asia/Shanghai",Collections.nCopies(29,slot(1,0,1))),Map.of("expectedVersion",2,"timeZone","Asia/Shanghai")))assertEquals(400,c.send("PUT",schedulePath(team),body,true,key()).statusCode());
        for(String field:List.of("expectedVersion","timeZone","availability")){var body=scheduleBody(2);body.put(field,null);assertEquals(400,c.send("PUT",schedulePath(team),body,true,key()).statusCode());}
        var fractional=slot(1,0,60);fractional.put("startMinute",0.5);assertEquals(400,c.send("PUT",schedulePath(team),scheduleBody(2,"Asia/Shanghai",List.of(fractional)),true,key()).statusCode());
        var dated=slot(1,0,60);dated.put("validFrom","2026-02-30");assertEquals(400,c.send("PUT",schedulePath(team),scheduleBody(2,"Asia/Shanghai",List.of(dated)),true,key()).statusCode());
        assertEquals(0,count("team_schedule_drafts",team));assertEquals(2,data(c.send("GET",schedulePath(team),null,false,null)).get("teamVersion").asLong());
    }
    @Test void canonicalReplayDoesNotDuplicateVersionEventOrNotification()throws Exception {
        var c=account();long team=prepared(c);String k=key();var first=data(c.send("PUT",schedulePath(team),scheduleBody(2),true,k));int events=count("team_draft_events",team);int notes=db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope);
        assertEquals(first,data(c.send("PUT",schedulePath(team),scheduleBody(2,"Asia/Shanghai",List.of(slot(7,1380,1440),slot(1,60,120))),true,k)));
        assertEquals(events,count("team_draft_events",team));assertEquals(notes,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope));
        assertEquals(409,c.send("PUT",schedulePath(team),scheduleBody(2,"America/New_York",List.of()),true,k).statusCode());assertEquals(409,c.send("PUT",schedulePath(team),scheduleBody(2),true,key()).statusCode());
    }
    @Test void pendingFreezeStillPermitsOldReceiptButCannotReopenDraft()throws Exception {
        var c=account();long team=prepared(c);String k=key();var first=data(c.send("PUT",schedulePath(team),scheduleBody(2),true,k));submitAt(c,team,3);
        assertEquals(first,data(c.send("PUT",schedulePath(team),scheduleBody(2),true,k)));assertEquals(409,c.send("PUT",schedulePath(team),scheduleBody(4),true,key()).statusCode());assertEquals("PENDING",data(c.send("GET",schedulePath(team),null,false,null)).get("reviewStatus").asText());
    }
    @Test void sameKeyConcurrentSavesPerformOnlyOneWrite()throws Exception{raceSchedule(false);}
    @Test void differentKeysConcurrentSavesHaveOnlyOneWinner()throws Exception{raceSchedule(true);}
    void raceSchedule(boolean different)throws Exception {
        var c=account();long team=prepared(c);String k=key();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return c.send("PUT",schedulePath(team),scheduleBody(2),true,k).statusCode();});var b=pool.submit(()->{start.await();return c.send("PUT",schedulePath(team),scheduleBody(2),true,different?key():k).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(different?List.of(200,409):List.of(200,200),codes);}
        finally{pool.shutdownNow();}assertEquals(3,data(c.send("GET",schedulePath(team),null,false,null)).get("teamVersion").asLong());assertEquals(2,count("team_schedule_draft_slots",team));assertEquals(2,count("team_draft_events",team));
    }
    @Test void simultaneousTagAndScheduleSaveShareTeamLockAndVersion()throws Exception {
        var c=account();long team=prepared(c);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return c.send("PUT",schedulePath(team),scheduleBody(2),true,key()).statusCode();});var b=pool.submit(()->{start.await();return c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(3,data(c.send("GET",schedulePath(team),null,false,null)).get("teamVersion").asLong());}
        finally{pool.shutdownNow();}
    }
    @Test void simultaneousSaveAndSubmissionCannotCopyHalfOfASchedule()throws Exception {
        var c=account();long team=prepared(c);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return c.send("PUT",schedulePath(team),scheduleBody(2),true,key());});var b=pool.submit(()->{start.await();return c.send("POST",submissions(team),Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key());});start.countDown();var saved=a.get(20,TimeUnit.SECONDS);var submitted=b.get(20,TimeUnit.SECONDS);var codes=new ArrayList<>(List.of(saved.statusCode(),submitted.statusCode()));Collections.sort(codes);assertEquals(List.of(200,409),codes);
            if(submitted.statusCode()==200){var frozen=snapshot(c,team,data(submitted).get("id").asLong()).get("schedule");assertTrue(frozen.get("timeZone").isNull());assertEquals(0,frozen.get("availability").size());}
            else{long id=submitAt(c,team,3).get("id").asLong();assertEquals(schedule(c,team),snapshot(c,team,id).get("schedule"));}
        }finally{pool.shutdownNow();}
    }
    @Test void uncommittedScheduleWriteIsNeverExposedByConcurrentRead()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",schedulePath(team),scheduleBody(2),true,key()));var original=data(c.send("GET",schedulePath(team),null,false,null));
        NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(i->{entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("controlled latch expired");return i.callRealMethod();}).when(target).publishTeamDraft(c.user,scope,revision,team,4);
        Future<HttpResponse<String>> write=null;
        try{write=pool.submit(()->c.send("PUT",schedulePath(team),scheduleBody(3,"America/New_York",List.of()),true,key()));assertTrue(entered.await(10,TimeUnit.SECONDS));assertEquals(original,data(c.send("GET",schedulePath(team),null,false,null)));}
        finally{release.countDown();try{if(write!=null)assertEquals(200,write.get(20,TimeUnit.SECONDS).statusCode());}finally{pool.shutdownNow();}}
        assertEquals("America/New_York",schedule(c,team).get("timeZone").asText());assertEquals(0,schedule(c,team).get("availability").size());
    }
    @Test void auditFailureRollsBackScheduleVersionAndReceiptAllowingSameKeyRetry()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",schedulePath(team),scheduleBody(2),true,key()));var original=schedule(c,team);db.update("INSERT INTO team_draft_events(team_id,version,actor_id) VALUES(?,4,?)",team,c.user);String k=key();var next=scheduleBody(3,"America/New_York",List.of());
        assertEquals(500,c.send("PUT",schedulePath(team),next,true,k).statusCode());assertEquals(original,schedule(c,team));assertEquals(3,data(c.send("GET",schedulePath(team),null,false,null)).get("teamVersion").asLong());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_SCHEDULE_DRAFT_SAVE' AND idempotency_key=?",Integer.class,c.user,k));
        db.update("DELETE FROM team_draft_events WHERE team_id=? AND version=4",team);data(c.send("PUT",schedulePath(team),next,true,k));assertEquals(0,schedule(c,team).get("availability").size());
    }
    @Test void notificationFailureRollsBackInitialHeaderSlotsAndEventThenSameKeySucceeds()throws Exception {
        var c=account();long team=prepared(c);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled team schedule notification failure")).doCallRealMethod().when(target).publishTeamDraft(c.user,scope,revision,team,3);String k=key();
        assertEquals(500,c.send("PUT",schedulePath(team),scheduleBody(2),true,k).statusCode());assertEquals(0,count("team_schedule_drafts",team));assertEquals(0,count("team_schedule_draft_slots",team));assertEquals(1,count("team_draft_events",team));
        data(c.send("PUT",schedulePath(team),scheduleBody(2),true,k));assertEquals(2,schedule(c,team).get("availability").size());
    }
    @Test void submitNotificationFailureRollsBackBothFrozenTablesAndOldKeyCanRetry()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",schedulePath(team),scheduleBody(2),true,key()));NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled submit failure after schedule snapshot")).doCallRealMethod().when(target).publishTeamSubmission(eq(c.user),eq(scope),eq(revision),eq(team),anyLong(),eq("PENDING"));String k=key();var body=Map.of("expectedVersion",3,"eligibilityAcknowledged",true);
        assertEquals(500,c.send("POST",submissions(team),body,true,k).statusCode());assertEquals(0,count("team_submission_schedules",team));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_submission_schedule_slots",Integer.class));assertEquals(0,count("team_recruitment_submissions",team));
        long id=data(c.send("POST",submissions(team),body,true,k)).get("id").asLong();assertEquals(schedule(c,team),snapshot(c,team,id).get("schedule"));
    }
    @Test void onlyAssignedReviewerCanInspectFrozenSchedule()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",schedulePath(team),scheduleBody(2),true,key()));long id=submitAt(c,team,3).get("id").asLong();var reviewer=account("MODERATOR");var other=account("MODERATOR");String route="/admin/team-recruitment-submissions/"+id;
        data(reviewer.send("POST",route+"/claim",Map.of("expectedVersion",1),true,key()));assertEquals(schedule(c,team),data(reviewer.send("GET",route,null,false,null)).get("snapshot").get("schedule"));assertEquals(404,other.send("GET",route,null,false,null).statusCode());
    }
    @Test void withdrawalAndLaterDraftCannotRewriteOldFrozenSchedule()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",schedulePath(team),scheduleBody(2),true,key()));var original=schedule(c,team);long old=submitAt(c,team,3).get("id").asLong();data(c.send("POST",submissions(team)+"/"+old+"/withdraw",Map.of("expectedVersion",4,"reason","合成时间修订"),true,key()));
        data(c.send("PUT",schedulePath(team),scheduleBody(5,"America/New_York",List.of()),true,key()));long fresh=submitAt(c,team,6).get("id").asLong();assertEquals(original,snapshot(c,team,old).get("schedule"));assertEquals("America/New_York",snapshot(c,team,fresh).get("schedule").get("timeZone").asText());
    }
    @Test void approvedSnapshotRequiresExplicitRevisionAndPublicDtoHasNoRawSchedule()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",schedulePath(team),scheduleBody(2),true,key()));var original=schedule(c,team);long id=submitAt(c,team,3).get("id").asLong();long version=approve(account("MODERATOR"),id).get("teamVersion").asLong();
        assertEquals(409,c.send("PUT",schedulePath(team),scheduleBody(version),true,key()).statusCode());data(c.send("POST",recruitment(team)+"/revise",Map.of("expectedVersion",version),true,key()));data(c.send("PUT",schedulePath(team),scheduleBody(version+1,"America/New_York",List.of()),true,key()));assertEquals(original,snapshot(c,team,id).get("schedule"));
        var publicView=data(new Client().send("GET","/teams/"+team,null,false,null));assertFalse(publicView.has("schedule"));assertFalse(publicView.toString().contains("availability"));
    }
    @Test void missingOldScheduleNeverBorrowsCurrentAvailability()throws Exception {
        var c=account();long team=prepared(c);long id=submitAt(c,team,2).get("id").asLong();data(c.send("POST",submissions(team)+"/"+id+"/withdraw",Map.of("expectedVersion",3,"reason","添加协作时段"),true,key()));data(c.send("PUT",schedulePath(team),scheduleBody(4),true,key()));assertTrue(snapshot(c,team,id).get("schedule").get("timeZone").isNull());assertEquals(0,snapshot(c,team,id).get("schedule").get("availability").size());
    }
    @Test void archivedExpiredDissolvedAndExhaustedContextsCannotAcceptNewWrites()throws Exception {
        var c=account();long team=prepared(c);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);assertEquals(404,c.send("PUT",schedulePath(team),scheduleBody(2),true,key()).statusCode());db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);
        when(clock.instant()).thenReturn(NOW.plusSeconds(1801));assertEquals(409,c.send("PUT",schedulePath(team),scheduleBody(2),true,key()).statusCode());when(clock.instant()).thenReturn(NOW);
        db.update("UPDATE teams SET version=? WHERE id=?",Long.MAX_VALUE,team);assertEquals(409,c.send("PUT",schedulePath(team),scheduleBody(Long.MAX_VALUE),true,key()).statusCode());db.update("UPDATE teams SET version=2 WHERE id=?",team);data(c.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",2,"reason","合成测试结束"),true,key()));assertEquals(409,c.send("PUT",schedulePath(team),scheduleBody(3),true,key()).statusCode());
    }
    @Test void captainChangeRevokesOldOwnersReadWriteAndSuccessfulReplayAccess()throws Exception {
        var c=account();long team=prepared(c);String k=key();data(c.send("PUT",schedulePath(team),scheduleBody(2),true,k));var successor=account();member(successor,team);db.update("UPDATE teams SET captain_id=? WHERE id=?",successor.user,team);
        assertEquals(404,c.send("GET",schedulePath(team),null,false,null).statusCode());assertEquals(404,c.send("PUT",schedulePath(team),scheduleBody(2),true,k).statusCode());assertEquals(2,schedule(successor,team).get("availability").size());
    }
    @Test void mysqlConstraintsProtectSlotRangesKeysAndSubmissionTeamScope()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",schedulePath(team),scheduleBody(2),true,key()));long id=submitAt(c,team,3).get("id").asLong();long second=prepared(account());
        for(String sql:List.of("INSERT INTO team_schedule_draft_slots VALUES("+team+",28,1,0,60,NULL,NULL)","INSERT INTO team_schedule_draft_slots VALUES("+team+",2,8,0,60,NULL,NULL)","INSERT INTO team_schedule_draft_slots VALUES("+team+",2,1,60,60,NULL,NULL)","INSERT INTO team_schedule_draft_slots VALUES("+team+",2,1,0,1441,NULL,NULL)","INSERT INTO team_schedule_draft_slots VALUES("+team+",2,1,0,60,'2026-11-23','2026-11-16')","INSERT INTO team_schedule_draft_slots VALUES(-1,0,1,0,60,NULL,NULL)","INSERT INTO team_schedule_draft_slots VALUES("+team+",0,1,0,60,NULL,NULL)","INSERT INTO team_submission_schedule_slots VALUES(-1,0,1,0,60,NULL,NULL)"))assertThrows(org.springframework.dao.DataAccessException.class,()->db.update(sql));
        db.update("DELETE FROM team_submission_schedules WHERE submission_id=?",id);assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_submission_schedule_slots WHERE submission_id=?",Integer.class,id));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_submission_schedules VALUES(?,?,'Asia/Shanghai')",id,second));
    }
    @Test void responsesAreNotCachedAndPublicAliasCannotReadPrivateSchedule()throws Exception {
        var c=account();long team=prepared(c);var response=c.send("GET",schedulePath(team),null,false,null);assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));assertEquals(404,c.send("GET","/teams/"+team+"/schedule-draft",null,false,null).statusCode());assertEquals(0,count("team_schedule_drafts",team));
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
        var c=new Client();c.token();String email="matching-tags-"+key()+"@example.invalid";
        c.user=Long.parseLong(data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化匹配条件测试","ageBand","ADULT"),true,null)).get("id").asText());users.add(c.user);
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
