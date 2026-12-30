package com.competitionpartner;

import com.competitionpartner.modules.notification.service.NotificationService;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.util.AopTestUtils;
import tools.jackson.databind.*;
import tools.jackson.databind.node.ObjectNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Synthetic competition fixtures; actual HTTP, security, services, transactions and MySQL constraints. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.auth-rate-limit.security-actions-per-minute=1000","app.teams.actions-per-minute=1000"})
class TeamSourceMigrationApiIT {
    static final Instant NOW=Instant.parse("2026-11-17T06:00:00Z");
    static final String PASSWORD="Synthetic-migration-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notifications;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>(),extraScopes=new ArrayList<>();
    Client captain,reviewer,applicant;
    long series,event,scope,revision,team;

    @Test void migrationPreservesCreationMembersPositionsAndHistoryAndRemainsPrivate()throws Exception {
        join(applicant);var members=members();var positions=positions();long v=version(),target=nextSource();
        long originalSubmission=db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team);
        var receipt=data(migrate(body(target),key()));assertEquals(v+1,receipt.get("version").asLong());assertTrue(receipt.get("reviewRequired").asBoolean());
        var detail=detail();assertEquals(Long.toString(revision),detail.get("creationCompetitionRevisionId").asText());assertEquals(Long.toString(target),detail.get("competitionRevisionId").asText());
        assertEquals(members,members());assertEquals(positions,positions());assertEquals("DRAFT",detail.get("reviewStatus").asText());
        assertNull(db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team));
        assertEquals(originalSubmission,db.queryForObject("SELECT recruitment_edit_base_id FROM teams WHERE id=?",Long.class,team));
        assertEquals("APPROVED",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,originalSubmission));
        assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());assertEquals(2,count("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind='TEAM_SOURCE_MIGRATED'",scope));
        assertEquals(1,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=? AND from_revision_id=? AND to_revision_id=? AND team_version=? AND confirmed=TRUE AND eligibility_acknowledged=TRUE",team,revision,target,v+1));
        assertTrue(data(captain.send("GET","/me/teams/"+team+"/source-migration-preview",null,false,null)).get("blockers").toString().contains("SOURCE_UNCHANGED"));
    }
    @Test void freshReviewRestoresNewSourceButNeverRebindsOldApplicationsOrInvitations()throws Exception {
        long application=apply(applicant,3);var invited=account();long invitation=invite(invited);long oldSubmission=db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team);
        long target=nextSource();data(migrate(body(target),key()));
        assertEquals(409,approveApplication(application).statusCode());assertEquals(409,acceptInvitation(invited,invitation).statusCode());
        long submission=submit();assertEquals(target,db.queryForObject("SELECT competition_revision_id FROM team_recruitment_submissions WHERE id=?",Long.class,submission));
        assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());review(submission);
        var visible=data(captain.send("GET","/teams/"+team,null,false,null));assertEquals(Long.toString(target),visible.get("team").get("competitionRevisionId").asText());
        assertEquals(409,approveApplication(application).statusCode());assertEquals(409,acceptInvitation(invited,invitation).statusCode());
        assertEquals(2,count("SELECT COUNT(*) FROM team_requests WHERE team_id=? AND submission_id=? AND state='PENDING'",team,oldSubmission));
        data(applicant.send("POST","/me/team-applications/"+application+"/withdraw",Map.of("expectedVersion",1,"reason","旧请求本人撤回"),true,key()));
        long fresh=apply(applicant,visible.get("team").get("recruitmentVersion").asLong());data(approveApplication(fresh));assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void simultaneousSameKeyReturnsOneReceiptAuditAndNotification()throws Exception {
        long target=nextSource();var body=body(target);String key=key();
        assertEquals(List.of(200,200),race(()->migrate(body,key).statusCode(),()->migrate(body,key).statusCode()));
        var a=data(migrate(body,key));var b=data(migrate(body,key));assertEquals(a,b);
        assertEquals(1,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team));assertEquals(1,count("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind='TEAM_SOURCE_MIGRATED'",scope));
        var changed=body.deepCopy();changed.put("reason","同键修改原因");assertEquals(409,migrate(changed,key).statusCode());
        nextSource();assertEquals(a,data(migrate(body,key))); // A replay reports the committed fact, not a fresh migration.
    }
    @Test void simultaneousDifferentKeysHaveOneWinner()throws Exception {
        long target=nextSource();var body=body(target);long v=version();
        assertEquals(List.of(200,409),race(()->migrate(body,key()).statusCode(),()->migrate(body,key()).statusCode()).stream().sorted().toList());
        assertEquals(v+1,version());assertEquals(1,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team));
    }
    @Test void staleTeamOrBoundSourceAndNonLatestTargetCannotMigrate()throws Exception {
        long target=nextSource();var before=detail();var input=body(target);
        var bad=input.deepCopy();bad.put("expectedVersion",version()+1);assertEquals(409,migrate(bad,key()).statusCode());
        bad=input.deepCopy();bad.put("expectedBoundRevisionId",target);assertEquals(409,migrate(bad,key()).statusCode());
        bad=input.deepCopy();bad.put("targetCompetitionRevisionId",revision);assertEquals(409,migrate(bad,key()).statusCode());
        assertEquals(before,detail());assertEquals(0,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team));
    }
    @Test void unchangedSourceIsRejectedWithoutAudit()throws Exception {
        var before=detail();assertEquals(409,migrate(body(revision),key()).statusCode());assertEquals(before,detail());assertEquals(0,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team));
    }
    @Test void oldPendingSubmissionMustBeWithdrawnBeforeMigration()throws Exception {
        data(captain.send("POST","/me/teams/"+team+"/recruitment-draft/revise",Map.of("expectedVersion",version()),true,key()));long pending=submit();long target=nextSource();
        assertEquals(409,migrate(body(target),key()).statusCode());assertEquals("PENDING",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,pending));
        data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions/"+pending+"/withdraw",Map.of("expectedVersion",version(),"reason","先撤回旧版审核"),true,key()));
        data(migrate(body(target),key()));assertEquals("WITHDRAWN",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,pending));
    }
    @Test void actualMembersAboveNewMaximumCannotMigrateOrBeRemovedAutomatically()throws Exception {
        join(applicant);join(account());var before=detail();var members=members();long target=nextSource();db.update("UPDATE competition_revisions SET max_members=2 WHERE id=?",target);
        assertEquals(409,migrate(body(target),key()).statusCode());assertEquals(before,detail());assertEquals(members,members());assertEquals(3,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void individualUnknownDeadlineExactCutoffSuspensionAndEndedSourcesAreBlocked()throws Exception {
        long target=nextSource();var input=body(target);long v=version();
        db.update("UPDATE competition_revisions SET entry_mode='INDIVIDUAL',min_members=1,max_members=1 WHERE id=?",target);assertEquals(409,migrate(input,key()).statusCode());
        db.update("UPDATE competition_revisions SET entry_mode='UNKNOWN',min_members=NULL,max_members=NULL,registration_closes_at=NULL WHERE id=?",target);assertEquals(409,migrate(input,key()).statusCode());
        db.update("UPDATE competition_revisions SET entry_mode='TEAM',min_members=2,max_members=5,registration_closes_at=? WHERE id=?",Timestamp.from(NOW),target);assertEquals(409,migrate(input,key()).statusCode());
        db.update("UPDATE competition_revisions SET registration_closes_at=?,registration_suspension='SUSPENDED' WHERE id=?",Timestamp.from(NOW.plusSeconds(3600)),target);assertEquals(409,migrate(input,key()).statusCode());
        db.update("UPDATE competition_revisions SET registration_suspension='UNREPORTED',event_progress='CANCELLED' WHERE id=?",target);assertEquals(409,migrate(input,key()).statusCode());
        db.update("UPDATE competition_revisions SET event_progress='ENDED' WHERE id=?",target);assertEquals(409,migrate(input,key()).statusCode());
        assertEquals(v,version());assertEquals(0,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team));
    }
    @Test void suspendedAndArchivedScopesDoNotPermitMigration()throws Exception {
        long target=nextSource();for(String state:List.of("SUSPENDED","ARCHIVED")){db.update("UPDATE competition_scopes SET publication_status=? WHERE id=?",state,scope);assertEquals(409,migrate(body(target),key()).statusCode());}
        assertEquals(Long.toString(revision),detail().get("competitionRevisionId").asText());
    }
    @Test void draftAdjustmentsRemainExplicitAndCannotBeSubmittedUntilRepaired()throws Exception {
        long target=nextSource();db.update("UPDATE competition_revisions SET max_members=2,registration_closes_at=? WHERE id=?",Timestamp.from(NOW.plusSeconds(900)),target);
        data(migrate(body(target),key()));assertEquals(3,detail().get("capacity").asInt());assertEquals(NOW.plusSeconds(1800).toString(),detail().get("recruitmentDeadline").asText());
        assertEquals(400,captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",version(),"eligibilityAcknowledged",true),true,key()).statusCode());
        var draft=detail();var save=Map.of("expectedVersion",version(),"content",Map.of("expectedCompetitionRevisionId",target,"name",draft.get("name").asText(),"goal",draft.get("goal").asText(),"capacity",2,"recruitmentDeadline",NOW.plusSeconds(600).toString(),"eligibilityAcknowledged",true),"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(Map.of("code","DEV","title","开发岗位","targetCount",1,"skills",List.of()),Map.of("code","DESIGN","title","设计岗位","targetCount",1,"skills",List.of())));
        data(captain.send("PUT","/me/teams/"+team+"/recruitment-draft",save,true,key()));long submission=submit();review(submission);assertEquals(200,captain.send("GET","/teams/"+team,null,false,null).statusCode());
    }
    @Test void closedRecruitmentStaysClosedAfterMigrationAndReview()throws Exception {
        data(captain.send("POST","/me/teams/"+team+"/close-recruitment",Map.of("expectedVersion",version(),"reason","合成关闭"),true,key()));long target=nextSource();data(migrate(body(target),key()));review(submit());
        assertEquals("CLOSED",detail().get("recruitmentStatus").asText());assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
    }
    @Test void completedTeamCannotMigrate()throws Exception {
        data(captain.send("POST","/me/teams/"+team+"/complete",Map.of("expectedVersion",version(),"reason","合成完成","confirmed",true),true,key()));long target=nextSource();assertEquals(409,migrate(body(target),key()).statusCode());assertEquals("COMPLETED",detail().get("lifecycle").asText());
    }
    @Test void currentCaptainCsrfStrictInputsAndNoRoleOrActorSpoofing()throws Exception {
        join(applicant);long target=nextSource();var input=body(target);long v=version();
        for(var reader:List.of(applicant,reviewer,account("ADMIN")))assertEquals(404,reader.send("POST",path(),input,true,key()).statusCode());
        var guest=new Client();guest.token();assertEquals(401,guest.send("POST",path(),input,true,key()).statusCode());assertEquals(403,captain.send("POST",path(),input,false,key()).statusCode());
        for(String field:List.of("confirmed","eligibilityAcknowledged"))for(Object value:List.of("true",1,false)){var bad=input.deepCopy();bad.set(field,json.valueToTree(value));assertEquals(400,migrate(bad,key()).statusCode());}
        var bad=input.deepCopy();bad.put("actor",captain.user);assertEquals(400,migrate(bad,key()).statusCode());bad=input.deepCopy();bad.put("role","ADMIN");assertEquals(400,migrate(bad,key()).statusCode());
        assertEquals(400,captain.send("POST",path()+"?actor=1",input,true,key()).statusCode());assertEquals(400,captain.send("POST","/me/teams/9223372036854775808/source-migrations",input,true,key()).statusCode());
        assertEquals(400,migrate(input,null).statusCode());assertEquals(400,migrate(input,"short").statusCode());bad=input.deepCopy();bad.put("reason","   ");assertEquals(400,migrate(bad,key()).statusCode());
        assertEquals(v,version());assertEquals(0,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team));
    }
    @Test void laterMemberNotificationFailureRollsBackSourceAuditAllNoticesAndReceipt()throws Exception {
        join(applicant);long target=nextSource(),v=version();var before=detail();var input=body(target);String key=key();
        NotificationService notice=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled source migration notice failure")).doCallRealMethod().when(notice).publishTeamSourceMigration(applicant.user,scope,target,team,v+1);
        assertEquals(500,migrate(input,key).statusCode());assertEquals(before,detail());assertEquals(0,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team));
        assertEquals(0,count("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind='TEAM_SOURCE_MIGRATED'",scope));assertEquals(0,count("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_SOURCE_MIGRATE'",captain.user));
        data(migrate(input,key));assertEquals(1,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team));assertEquals(2,count("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind='TEAM_SOURCE_MIGRATED'",scope));
    }
    @Test void sourceChangedAfterPreviewRequiresFreshExplicitTarget()throws Exception {
        long target=nextSource();var stale=body(target);long newest=nextSource();assertEquals(409,migrate(stale,key()).statusCode());data(migrate(body(newest),key()));assertEquals(Long.toString(newest),detail().get("competitionRevisionId").asText());
    }
    @Test void migrationAndCompletionRaceKeepsOneConsistentTransition()throws Exception {
        long target=nextSource(),v=version();var input=body(target);
        assertEquals(List.of(200,409),race(()->migrate(input,key()).statusCode(),()->captain.send("POST","/me/teams/"+team+"/complete",Map.of("expectedVersion",v,"reason","并发完成","confirmed",true),true,key()).statusCode()).stream().sorted().toList());
        assertEquals(v+1,version());int moved=count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team);
        assertEquals(moved==1?"ACTIVE":"COMPLETED",detail().get("lifecycle").asText());assertEquals(moved==1?1:0,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void migrationAndMemberExitRaceDoesNotLoseMembershipOrVersion()throws Exception {
        long membership=join(applicant),target=nextSource(),v=version();var input=body(target);
        assertEquals(List.of(200,409),race(()->migrate(input,key()).statusCode(),()->applicant.send("POST","/me/team-memberships/"+membership+"/leave",Map.of("expectedTeamVersion",v,"reasonCode","SCHEDULE_CHANGED"),true,key()).statusCode()).stream().sorted().toList());
        assertEquals(v+1,version());assertEquals(count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team)==1?2:1,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void repeatedSourceUpdatesKeepOriginalCreationAndMigrationChain()throws Exception {
        long first=nextSource();data(migrate(body(first),key()));long second=nextSource();data(migrate(body(second),key()));
        assertEquals(Long.toString(revision),detail().get("creationCompetitionRevisionId").asText());assertEquals(Long.toString(second),detail().get("competitionRevisionId").asText());
        assertEquals(2,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=?",team));assertEquals(1,count("SELECT COUNT(*) FROM team_source_migrations WHERE team_id=? AND from_revision_id=? AND to_revision_id=?",team,first,second));
    }
    @Test void legacyNullSourceAndSameScopeDatabaseForeignKeyAreEnforced()throws Exception {
        db.update("UPDATE teams SET working_revision_id=NULL WHERE id=?",team);assertEquals(Long.toString(revision),detail().get("competitionRevisionId").asText());
        long other=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,scope_name) VALUES(?,?,'ALT','合成另一赛道')",event,captain.user);extraScopes.add(other);
        long foreign=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone) VALUES(?,?,'合成另一赛道','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai')",other,captain.user);
        long target=nextSource();var bad=body(target);bad.put("targetCompetitionRevisionId",foreign);assertEquals(409,migrate(bad,key()).statusCode());
        assertThrows(DataIntegrityViolationException.class,()->db.update("UPDATE teams SET working_revision_id=? WHERE id=?",foreign,team));
        data(migrate(body(target),key()));assertEquals(revision,db.queryForObject("SELECT creation_revision_id FROM teams WHERE id=?",Long.class,team));
    }
    @Test void formerCaptainCannotReplayCommittedMigrationAfterTransfer()throws Exception {
        long membership=join(applicant),target=nextSource();var input=body(target);String key=key();data(migrate(input,key));
        long transfer=data(captain.send("POST","/me/teams/"+team+"/captain-transfers",Map.of("expectedTeamVersion",version(),"targetMembershipId",membership,"message","合成转让"),true,key())).get("id").asLong();
        data(applicant.send("POST","/me/captain-transfers/"+transfer+"/accept",Map.of("expectedVersion",1,"expectedTeamVersion",version(),"reason","合成接任","confirmed",true),true,key()));
        assertEquals(404,migrate(input,key).statusCode());var current=data(applicant.send("GET","/me/teams/"+team,null,false,null));assertEquals(Long.toString(target),current.get("competitionRevisionId").asText());assertEquals(Long.toString(revision),current.get("creationCompetitionRevisionId").asText());
    }

    String path(){return "/me/teams/"+team+"/source-migrations";}
    String key(){return UUID.randomUUID().toString();}
    JsonNode data(HttpResponse<String> response){assertTrue(response.statusCode()==200 || response.statusCode()==201,response.body());return json.readTree(response.body()).get("data");}
    JsonNode detail()throws Exception{return data(captain.send("GET","/me/teams/"+team,null,false,null));}
    long version()throws Exception{return detail().get("version").asLong();}
    ObjectNode body(long target)throws Exception{return json.valueToTree(Map.of("expectedVersion",version(),"expectedBoundRevisionId",detail().get("competitionRevisionId").asLong(),"targetCompetitionRevisionId",target,"reason","确认合成新版来源，非官方核验","confirmed",true,"eligibilityAcknowledged",true));}
    HttpResponse<String> migrate(Object body,String key)throws Exception{return captain.send("POST",path(),body,true,key);}
    List<Map<String,Object>> members(){return db.queryForList("SELECT * FROM team_memberships WHERE team_id=? ORDER BY id",team);}
    List<Map<String,Object>> positions(){return db.queryForList("SELECT * FROM team_positions WHERE team_id=? ORDER BY id",team);}
    int count(String sql,Object...args){return db.queryForObject(sql,Integer.class,args);}
    long apply(Client candidate,long version)throws Exception{return data(candidate.send("POST","/teams/"+team+"/applications",Map.of("expectedRecruitmentVersion",version,"positionCode","DESIGN","message","合成申请","eligibilityAcknowledged",true),true,key())).get("id").asLong();}
    HttpResponse<String> approveApplication(long id)throws Exception{return captain.send("POST","/me/teams/"+team+"/applications/"+id+"/approve",Map.of("expectedVersion",1,"reason","合成批准","eligibilityAcknowledged",true),true,key());}
    long join(Client candidate)throws Exception{data(approveApplication(apply(candidate,3)));return db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,candidate.user);}
    long invite(Client candidate)throws Exception{data(candidate.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",true),true,null));return data(captain.send("POST","/me/teams/"+team+"/invitations",Map.of("targetUserId",candidate.user,"expectedRecruitmentVersion",3,"positionCode","DESIGN","message","合成邀请","eligibilityAcknowledged",true),true,key())).get("id").asLong();}
    HttpResponse<String> acceptInvitation(Client candidate,long id)throws Exception{return candidate.send("POST","/me/team-invitations/"+id+"/accept",Map.of("expectedVersion",1,"expectedRecruitmentVersion",3,"reason","合成接受","eligibilityAcknowledged",true,"confirmed",true),true,key());}
    long submit()throws Exception{return data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",version(),"eligibilityAcknowledged",true),true,key())).get("id").asLong();}
    void review(long submission)throws Exception{String p="/admin/team-recruitment-submissions/"+submission;data(reviewer.send("POST",p+"/claim",Map.of("expectedVersion",1),true,key()));data(reviewer.send("POST",p+"/approve",Map.of("expectedVersion",2,"reason","合成夹具审核，不代表运营核实","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key()));}
    long nextSource(){long no=db.queryForObject("SELECT MAX(revision_no)+1 FROM competition_revisions WHERE scope_id=?",Long.class,scope);long next=insert("INSERT INTO competition_revisions(scope_id,revision_no,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?, ?,?,'合成新版来源，非真实赛事','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,no,captain.user,Timestamp.from(NOW.plusSeconds(3600)));db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",next,next,scope);return next;}
    List<Integer> race(Callable<Integer> a,Callable<Integer> b)throws Exception{var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);try{var x=pool.submit(()->{gate.await();return a.call();});var y=pool.submit(()->{gate.await();return b.call();});gate.countDown();return List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS));}finally{pool.shutdownNow();}}
    long insert(String sql,Object...args){var key=new GeneratedKeyHolder();db.update(c->{var statement=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)statement.setObject(i+1,args[i]);return statement;},key);return key.getKey().longValue();}
    class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();long user;String csrf;
        HttpResponse<String> send(String method,String path,Object body,boolean token,String key)throws Exception{var r=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(20));if(token && csrf!=null)r.header("X-CSRF-TOKEN",csrf);if(key!=null)r.header("Idempotency-Key",key);if(body!=null)r.header("Content-Type","application/json");return http.send(r.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());}
        void token()throws Exception{csrf=data(send("GET","/auth/csrf",null,false,null)).get("token").asText();}
    }
    Client account(String...roles)throws Exception{var c=new Client();c.token();String email="migration-"+key()+"@example.invalid";c.user=data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化来源迁移演示","ageBand","ADULT"),true,null)).get("id").asLong();users.add(c.user);for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true,null));c.token();return c;}
    @BeforeEach void fixture()throws Exception {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));when(clock.instant()).thenReturn(NOW);when(clock.millis()).thenReturn(NOW.toEpochMilli());when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        captain=account();reviewer=account("MODERATOR");applicant=account();
        series=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,'迁移自动化系列（非真实）','演示，不是主办方')",captain.user);
        event=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'synthetic','合成届次')",series,captain.user);
        scope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,captain.user);
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'来源迁移测试赛事（非真实）','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,captain.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);
        var content=Map.of("expectedCompetitionRevisionId",revision,"name","来源迁移演示团队（非真实）","goal","只测试站内逻辑，不是官方报名","capacity",3,"recruitmentDeadline",NOW.plusSeconds(1800).toString(),"eligibilityAcknowledged",true);
        team=data(captain.send("POST","/competitions/"+scope+"/teams",content,true,key())).get("id").asLong();
        data(captain.send("PUT","/me/teams/"+team+"/recruitment-draft",Map.of("expectedVersion",1,"content",content,"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(Map.of("code","DEV","title","开发岗位","targetCount",1,"skills",List.of()),Map.of("code","DESIGN","title","设计岗位","targetCount",2,"skills",List.of()))),true,key()));review(submit());
    }
    @AfterEach void cleanup(){
        if(scope!=0){String teams="SELECT id FROM teams WHERE scope_id="+scope;
            db.update("DELETE FROM team_source_migrations WHERE scope_id=?",scope);
            db.update("DELETE e FROM captain_transfer_events e JOIN captain_transfers r ON r.id=e.transfer_id WHERE r.scope_id=?",scope);db.update("DELETE FROM captain_transfers WHERE scope_id=?",scope);
            db.update("DELETE e FROM team_request_events e JOIN team_requests r ON r.id=e.request_id WHERE r.scope_id=?",scope);db.update("DELETE p FROM pending_team_requests p JOIN team_requests r ON r.id=p.request_id WHERE r.scope_id=?",scope);db.update("DELETE FROM team_requests WHERE scope_id=?",scope);
            db.update("UPDATE teams SET recruitment_edit_base_id=NULL,approved_submission_id=NULL WHERE scope_id=?",scope);db.update("DELETE FROM notifications WHERE scope_id=?",scope);
            db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions r ON r.id=e.submission_id WHERE r.scope_id=?",scope);db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.scope_id=?",scope);db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_recruitment_submissions WHERE scope_id=?",scope);
            db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);db.update("DELETE FROM team_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_draft_events WHERE team_id IN ("+teams+")");
            db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+teams+")");db.update("DELETE FROM team_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_revisions WHERE team_id IN ("+teams+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
            for(long extra:extraScopes){db.update("DELETE FROM competition_revisions WHERE scope_id=?",extra);db.update("DELETE FROM competition_scopes WHERE id=?",extra);}
            db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);db.update("DELETE FROM competition_scopes WHERE id=?",scope);db.update("DELETE FROM competition_events WHERE id=?",event);db.update("DELETE FROM competition_series WHERE id=?",series);
        }
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
}
