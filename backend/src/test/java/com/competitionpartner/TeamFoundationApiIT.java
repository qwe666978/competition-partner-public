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

/** SQL fixtures mark a demonstration competition approved; they do not test human source verification. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000"})
class TeamFoundationApiIT {
    @Test void submittedSkillsStayUnchangedAfterWithdrawalAndLiveDraftEdits() throws Exception {
        var c=account();long team=prepared(c);var b=recruitmentBody();b.put("expectedVersion",2);long skill=db.queryForObject("SELECT id FROM skills WHERE code='JAVA'",Long.class);b.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",3,"skills",List.of(Map.of("skillId",skill,"requiredLevel",3,"importance",2,"hardRequired",true)))));data(c.send("PUT",recruitment(team),b,true,key()));long id=data(c.send("POST",submissions(team),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key())).get("id").asLong();
        data(c.send("POST",submissions(team)+"/"+id+"/withdraw",Map.of("expectedVersion",4,"reason","补充技能"),true,key()));b.put("expectedVersion",5);b.put("positions",List.of(Map.of("code","DEV","title","开发新版","targetCount",3,"skills",List.of(Map.of("skillId",skill,"requiredLevel",1,"importance",1,"hardRequired",false)))));data(c.send("PUT",recruitment(team),b,true,key()));
        var snapshot=data(c.send("GET",submissions(team)+"/"+id,null,false,null));var saved=snapshot.get("positions").get(0).get("skills").get(0);assertEquals(3,saved.get("requiredLevel").asInt());assertEquals("Java",saved.get("name").asText());assertEquals("TECHNOLOGY",saved.get("domain").asText());assertTrue(saved.get("hardRequired").asBoolean());assertEquals("开发",snapshot.get("positions").get(0).get("title").asText());
    }
    @Test void pendingSlotIsProtectedByRealMySqlUniqueConstraint() throws Exception {
        var c=account();long team=prepared(c);long id=submit(c,team,key()).get("id").asLong();assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_recruitment_submissions(team_id,scope_id,competition_revision_id,submitted_version,submitted_by,name,goal,capacity,recruitment_deadline,cooperation_mode,city_text,captain_position_code,created_at) SELECT team_id,scope_id,competition_revision_id,submitted_version+100,submitted_by,name,goal,capacity,recruitment_deadline,cooperation_mode,city_text,captain_position_code,created_at FROM team_recruitment_submissions WHERE id=?",id));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_recruitment_submissions SET state='WITHDRAWN',closed_by=?,close_reason='invalid fixture',closed_at=NULL WHERE id=?",c.user,id));
    }
    @Test void cancellationNotificationFailureRollsBackTeamAndPendingSubmission() throws Exception {
        var c=account();long team=prepared(c);long id=submit(c,team,key()).get("id").asLong();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled cancellation notification failure")).doCallRealMethod().when(target).publishTeamSubmission(eq(c.user),eq(scope),eq(revision),eq(team),eq(id),eq("CANCELLED"));String key=key();var b=Map.of("expectedVersion",3,"reason","取消测试");assertEquals(500,c.send("POST","/me/teams/"+team+"/dissolve",b,true,key).statusCode());assertEquals("PENDING",data(c.send("GET",submissions(team)+"/"+id,null,false,null)).get("state").asText());assertEquals(1,data(c.send("GET","/me/teams/"+team,null,false,null)).get("memberCount").asInt());data(c.send("POST","/me/teams/"+team+"/dissolve",b,true,key));
    }
    String submissions(long team){return "/me/teams/"+team+"/recruitment-submissions";}
    long prepared(Client c) throws Exception {long team=create(c);data(c.send("PUT",recruitment(team),recruitmentBody(),true,key()));return team;}
    JsonNode submit(Client c,long team,String key) throws Exception {return data(c.send("POST",submissions(team),Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key));}
    @Test void submissionFreezesDraftAndCopiesPrivateSnapshot() throws Exception {
        var c=account();long team=prepared(c);var receipt=submit(c,team,key());long id=receipt.get("id").asLong();var snapshot=data(c.send("GET",submissions(team)+"/"+id,null,false,null));assertEquals("PENDING",snapshot.get("state").asText());assertEquals(1,snapshot.get("positions").size());assertEquals(3,snapshot.get("positions").get(0).get("targetCount").asInt());assertEquals(c.user,db.queryForObject("SELECT submitted_by FROM team_recruitment_submissions WHERE id=?",Long.class,id).longValue());
        assertEquals("PENDING",data(c.send("GET","/me/teams/"+team,null,false,null)).get("reviewStatus").asText());var edit=recruitmentBody();edit.put("expectedVersion",3);assertEquals(409,c.send("PUT",recruitment(team),edit,true,key()).statusCode());assertEquals(1,data(c.send("GET",submissions(team),null,false,null)).get("total").asInt());
    }
    @Test void withdrawalUnlocksDraftButNeverChangesOldSnapshot() throws Exception {
        var c=account();long team=prepared(c);long id=submit(c,team,key()).get("id").asLong();data(c.send("POST",submissions(team)+"/"+id+"/withdraw",Map.of("expectedVersion",3,"reason","补充招募内容"),true,key()));var b=recruitmentBody();b.put("expectedVersion",4);var content=body();content.put("goal","修改后的草稿目标");b.put("content",content);data(c.send("PUT",recruitment(team),b,true,key()));var old=data(c.send("GET",submissions(team)+"/"+id,null,false,null));assertEquals("WITHDRAWN",old.get("state").asText());assertNotEquals("修改后的草稿目标",old.get("goal").asText());assertEquals("修改后的草稿目标",data(c.send("GET",recruitment(team),null,false,null)).get("team").get("goal").asText());
    }
    @Test void submissionAccessIsOwnerOnlyEvenForAdminAndCsrfIsRequired() throws Exception {
        var c=account();long team=prepared(c);long id=submit(c,team,key()).get("id").asLong();var other=account("ADMIN");assertEquals(404,other.send("GET",submissions(team)+"/"+id,null,false,null).statusCode());assertEquals(404,other.send("POST",submissions(team),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode());assertEquals(403,c.send("POST",submissions(team)+"/"+id+"/withdraw",Map.of("expectedVersion",3,"reason","测试"),false,key()).statusCode());assertEquals(401,new Client().send("GET",submissions(team),null,false,null).statusCode());assertEquals(400,c.send("GET",submissions(team)+"?page=1&page=2",null,false,null).statusCode());
    }
    @Test void submissionRequiresCompleteDraftAndExplicitAcknowledgment() throws Exception {
        var c=account();long team=create(c);assertEquals(400,c.send("POST",submissions(team),Map.of("expectedVersion",1,"eligibilityAcknowledged",true),true,key()).statusCode());assertEquals(400,c.send("POST",submissions(team),Map.of("expectedVersion",1,"eligibilityAcknowledged",false),true,key()).statusCode());assertEquals(400,c.send("POST",submissions(team),Map.of("expectedVersion",1,"eligibilityAcknowledged",true,"actorId",c.user),true,key()).statusCode());
    }
    @Test void submissionAndWithdrawalReplaysDoNotDuplicateOrReopen() throws Exception {
        var c=account();long team=prepared(c);String key=key();long id=submit(c,team,key).get("id").asLong();assertEquals(id,submit(c,team,key).get("id").asLong());String withdrawKey=key();var b=Map.of("expectedVersion",3,"reason","补充");data(c.send("POST",submissions(team)+"/"+id+"/withdraw",b,true,withdrawKey));data(c.send("POST",submissions(team)+"/"+id+"/withdraw",b,true,withdrawKey));submit(c,team,key);assertEquals("WITHDRAWN",data(c.send("GET",submissions(team)+"/"+id,null,false,null)).get("state").asText());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_recruitment_submissions WHERE team_id=?",Integer.class,team));
    }
    @Test void concurrentSubmissionsHaveOneWinner() throws Exception {
        var c=account();long team=prepared(c);var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);try{Callable<Integer> action=()->{start.await();return c.send("POST",submissions(team),Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key()).statusCode();};var a=pool.submit(action);var b=pool.submit(action);start.countDown();assertEquals(List.of(200,409),java.util.stream.Stream.of(a.get(),b.get()).sorted().toList());}finally{pool.shutdownNow();}
    }
    @Test void submissionNotificationFailureRollsBackSnapshotAndVersion() throws Exception {
        var c=account();long team=prepared(c);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled submit notification failure")).doCallRealMethod().when(target).publishTeamSubmission(eq(c.user),eq(scope),eq(revision),eq(team),anyLong(),eq("PENDING"));String key=key();assertEquals(500,c.send("POST",submissions(team),Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key).statusCode());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_recruitment_submissions WHERE team_id=?",Integer.class,team));assertEquals(2,data(c.send("GET","/me/teams/"+team,null,false,null)).get("version").asInt());submit(c,team,key);
    }
    @Test void dissolvingCancelsPendingSubmissionInSameTransaction() throws Exception {
        var c=account();long team=prepared(c);long id=submit(c,team,key()).get("id").asLong();data(c.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",3,"reason","结束测试"),true,key()));assertEquals("CANCELLED",data(c.send("GET",submissions(team)+"/"+id,null,false,null)).get("state").asText());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,team));
    }
    @Test void archivedCompetitionBlocksNewSubmitButAllowsWithdrawal() throws Exception {
        var c=account();long team=prepared(c);long id=submit(c,team,key()).get("id").asLong();db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);data(c.send("POST",submissions(team)+"/"+id+"/withdraw",Map.of("expectedVersion",3,"reason","来源需复核"),true,key()));assertEquals(404,c.send("POST",submissions(team),Map.of("expectedVersion",4,"eligibilityAcknowledged",true),true,key()).statusCode());
    }
    @Test void recruitmentOpenApiDoesNotOverwriteExistingDraftContract() throws Exception {
        var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());var spec=json.readTree(response.body());var schemas=spec.get("components").get("schemas");
        assertTrue(schemas.get("Draft").get("properties").has("identity"));assertTrue(schemas.get("RecruitmentDraft").get("properties").has("positions"));assertTrue(schemas.get("RecruitmentPositionInput").get("properties").has("skills"));
    }
    @Test void recruitmentOfflineCityLimitsAndUnavailableSource() throws Exception {
        var c=account();long id=create(c);var b=recruitmentBody();b.put("cooperationMode","OFFLINE");assertEquals(400,c.send("PUT",recruitment(id),b,true,key()).statusCode());
        b.put("cityText","演示城市（非精确地址）");data(c.send("PUT",recruitment(id),b,true,key()));b.put("expectedVersion",2);
        db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);assertEquals(404,c.send("PUT",recruitment(id),b,true,key()).statusCode());assertEquals("OFFLINE",data(c.send("GET",recruitment(id),null,false,null)).get("cooperationMode").asText());
    }
    @Test void recruitmentRejectsUnknownSkillAndOutOfRangeLevel() throws Exception {
        var c=account();long id=create(c);var b=recruitmentBody();
        for(var s:List.of(Map.of("skillId",Long.MAX_VALUE,"requiredLevel",3,"importance",1,"hardRequired",true),Map.of("skillId",1,"requiredLevel",6,"importance",1,"hardRequired",true))){b.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",3,"skills",List.of(s))));assertEquals(400,c.send("PUT",recruitment(id),b,true,key()).statusCode());}
    }
    String recruitment(long id){return "/me/teams/"+id+"/recruitment-draft";}
    Map<String,Object> recruitmentBody(){return new LinkedHashMap<>(Map.of("expectedVersion",1,"content",body(),"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(Map.of("code","DEV","title","开发","targetCount",3,"skills",List.of()))));}
    @Test void recruitmentSaveKeepsCaptainAndStablePositionAndPrivateProjection() throws Exception {
        var c=account();long id=create(c);String key=key();assertEquals(0,data(c.send("GET",recruitment(id),null,false,null)).get("positions").size());var b=recruitmentBody();data(c.send("PUT",recruitment(id),b,true,key));
        var first=data(c.send("GET",recruitment(id),null,false,null));assertEquals(2,first.get("team").get("version").asInt());assertEquals("DEV",first.get("captainPositionCode").asText());assertEquals(1,first.get("team").get("memberCount").asInt());String position=first.get("positions").get(0).get("id").asText();
        b.put("expectedVersion",2);data(c.send("PUT",recruitment(id),b,true,key()));assertEquals(position,data(c.send("GET",recruitment(id),null,false,null)).get("positions").get(0).get("id").asText());
        assertEquals("DRAFT",data(c.send("GET",recruitment(id),null,false,null)).get("team").get("reviewStatus").asText());
    }
    @Test void recruitmentOnlyCaptainAndCsrfAndStrictInput() throws Exception {
        var c=account();long id=create(c);var other=account("ADMIN");
        assertEquals(404,other.send("GET",recruitment(id),null,false,null).statusCode());assertEquals(404,other.send("PUT",recruitment(id),recruitmentBody(),true,key()).statusCode());assertEquals(403,c.send("PUT",recruitment(id),recruitmentBody(),false,key()).statusCode());assertEquals(401,new Client().send("GET",recruitment(id),null,false,null).statusCode());
        var b=recruitmentBody();b.put("actorId",c.user);assertEquals(400,c.send("PUT",recruitment(id),b,true,key()).statusCode());assertEquals(400,c.send("GET",recruitment(id)+"?version=1",null,false,null).statusCode());
    }
    @Test void recruitmentDuplicateInvalidAndMissingCaptainPositionsRejected() throws Exception {
        var c=account();long id=create(c);var b=recruitmentBody();b.put("captainPositionCode","MISSING");assertEquals(400,c.send("PUT",recruitment(id),b,true,key()).statusCode());
        b=recruitmentBody();b.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",2,"skills",List.of())));assertEquals(400,c.send("PUT",recruitment(id),b,true,key()).statusCode());
        b=recruitmentBody();b.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",1,"skills",List.of()),Map.of("code","DEV","title","重复","targetCount",2,"skills",List.of())));assertEquals(400,c.send("PUT",recruitment(id),b,true,key()).statusCode());
    }
    @Test void recruitmentSkillValidationAndPersistence() throws Exception {
        var c=account();long id=create(c);long skill=db.queryForObject("SELECT id FROM skills WHERE code='JAVA'",Long.class);var b=recruitmentBody();
        var s=Map.of("skillId",skill,"requiredLevel",3,"importance",2,"hardRequired",true);b.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",3,"skills",List.of(s))));data(c.send("PUT",recruitment(id),b,true,key()));
        assertEquals(3,data(c.send("GET",recruitment(id),null,false,null)).get("positions").get(0).get("skills").get(0).get("requiredLevel").asInt());
        b.put("expectedVersion",2);b.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",3,"skills",List.of(s,s))));assertEquals(400,c.send("PUT",recruitment(id),b,true,key()).statusCode());
    }
    @Test void recruitmentIdempotencyAndConflictAndDissolvedReplay() throws Exception {
        var c=account();long id=create(c);var b=recruitmentBody();String key=key();data(c.send("PUT",recruitment(id),b,true,key));data(c.send("PUT",recruitment(id),b,true,key));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_draft_events WHERE team_id=?",Integer.class,id));
        assertEquals(409,c.send("PUT",recruitment(id),b,true,key()).statusCode());data(c.send("POST","/me/teams/"+id+"/dissolve",Map.of("expectedVersion",2,"reason","测试"),true,key()));data(c.send("PUT",recruitment(id),b,true,key));assertEquals(409,c.send("PUT",recruitment(id),b,true,key()).statusCode());
    }
    @Test void recruitmentCannotDeleteReferencedCaptainPosition() throws Exception {
        var c=account();long id=create(c);var b=recruitmentBody();data(c.send("PUT",recruitment(id),b,true,key()));b.put("expectedVersion",2);b.put("captainPositionCode","NEW");b.put("positions",List.of(Map.of("code","NEW","title","新岗位","targetCount",3,"skills",List.of())));assertEquals(409,c.send("PUT",recruitment(id),b,true,key()).statusCode());
    }
    @Test void recruitmentConcurrentWritesHaveSingleWinner() throws Exception {
        var c=account();long id=create(c);var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);try{Callable<Integer> task=()->{start.await();return c.send("PUT",recruitment(id),recruitmentBody(),true,key()).statusCode();};var a=pool.submit(task);var b=pool.submit(task);start.countDown();assertEquals(List.of(200,409),java.util.stream.Stream.of(a.get(),b.get()).sorted().toList());}finally{pool.shutdownNow();}
    }
    @Test void recruitmentNotificationFailureRollsBackPositionsAndMembershipAndVersion() throws Exception {
        var c=account();long id=create(c);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled draft notification failure")).doCallRealMethod().when(target).publishTeamDraft(eq(c.user),eq(scope),eq(revision),eq(id),eq(2L));String key=key();
        assertEquals(500,c.send("PUT",recruitment(id),recruitmentBody(),true,key).statusCode());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_positions WHERE team_id=?",Integer.class,id));assertEquals(1,data(c.send("GET","/me/teams/"+id,null,false,null)).get("version").asInt());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_draft_events WHERE team_id=?",Integer.class,id));data(c.send("PUT",recruitment(id),recruitmentBody(),true,key));
    }
    @Test void unknownClosedAndSuspendedRegistrationBlockCreation() throws Exception {
        var c=account();
        db.update("UPDATE competition_revisions SET registration_closes_at=NULL WHERE id=?",revision);
        assertEquals(409,create(c,body(),key()).statusCode());
        db.update("UPDATE competition_revisions SET registration_closes_at=? WHERE id=?",Timestamp.from(NOW),revision);
        assertEquals(409,create(c,body(),key()).statusCode());
        db.update("UPDATE competition_revisions SET registration_closes_at=?,registration_suspension='SUSPENDED' WHERE id=?",Timestamp.from(NOW.plusSeconds(3600)),revision);
        assertEquals(409,create(c,body(),key()).statusCode());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM teams WHERE scope_id=?",Integer.class,scope));
    }
    @Test void membershipContextCannotBeForgedInDatabase() throws Exception {
        var c=account();long id=create(c);var other=account();
        long member=db.queryForObject("SELECT id FROM team_memberships WHERE team_id=?",Long.class,id);
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) VALUES(?,?,?,?)",scope,other.user,id,member));
    }
    @Test void dissolveNotificationFailureRollsBackReleaseAndHistory() throws Exception {
        var c=account();long id=create(c);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled dissolve notification failure")).doCallRealMethod().when(target).publishTeam(eq(c.user),eq(scope),eq(revision),eq(id),eq(2L),eq(true));
        var b=Map.of("expectedVersion",1,"reason","自动化回滚验证");String k=key();
        assertEquals(500,c.send("POST","/me/teams/"+id+"/dissolve",b,true,k).statusCode());
        assertEquals(1,data(c.send("GET","/me/teams/"+id,null,false,null)).get("memberCount").asInt());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_events WHERE team_id=?",Integer.class,id));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_memberships WHERE team_id=? AND left_at IS NULL",Integer.class,id));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_DISSOLVE'",Integer.class,c.user));
        data(c.send("POST","/me/teams/"+id+"/dissolve",b,true,k));
    }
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
        var c=new Client();c.token();String email="team-"+key()+"@example.invalid";
        c.user=Long.parseLong(data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化团队演示","ageBand","ADULT"),true,null)).get("id").asText());users.add(c.user);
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
        if(scope!=0){db.update("UPDATE teams SET approved_submission_id=NULL WHERE scope_id=?",scope);String teams="SELECT id FROM teams WHERE scope_id="+scope;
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
    @Test void captainCountsAndPrivateReadIncludesHistory() throws Exception {var c=account();long id=create(c);var d=data(c.send("GET","/me/teams/"+id,null,false,null));assertEquals(1,d.get("memberCount").asInt());assertEquals("DRAFT",d.get("reviewStatus").asText());assertEquals(1,data(c.send("GET","/me/teams",null,false,null)).get("total").asInt());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE scope_id=?",Integer.class,scope));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND kind='TEAM_CREATED'",Integer.class,c.user));}
    @Test void guestCsrfOtherUserAndAdminCannotAccess() throws Exception {var c=account();long id=create(c);var other=account("ADMIN");assertEquals(404,other.send("GET","/me/teams/"+id,null,false,null).statusCode());assertEquals(404,other.send("POST","/me/teams/"+id+"/dissolve",Map.of("expectedVersion",1,"reason","越权"),true,key()).statusCode());assertEquals(403,c.send("POST","/competitions/"+scope+"/teams",body(),false,key()).statusCode());assertEquals(401,new Client().send("GET","/me/teams",null,false,null).statusCode());assertEquals(0,data(other.send("GET","/me/teams",null,false,null)).get("total").asInt());}
    @Test void idempotencyReplaysAfterDissolveWithoutCreatingAgain() throws Exception {var c=account();String k=key();long id=data(create(c,body(),k)).get("id").asLong();data(c.send("POST","/me/teams/"+id+"/dissolve",Map.of("expectedVersion",1,"reason","自动化结束"),true,key()));assertEquals(id,data(create(c,body(),k)).get("id").asLong());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE scope_id=?",Integer.class,scope));var changed=body();changed.put("name","新请求");assertEquals(409,create(c,changed,k).statusCode());}
    @Test void dissolveReleasesAndRetainsMembershipAndEvents() throws Exception {var c=account();long id=create(c);String k=key();var b=Map.of("expectedVersion",1,"reason","自动化结束");assertEquals("DISSOLVED",data(c.send("POST","/me/teams/"+id+"/dissolve",b,true,k)).get("lifecycle").asText());data(c.send("POST","/me/teams/"+id+"/dissolve",b,true,k));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_memberships WHERE team_id=? AND left_at IS NOT NULL",Integer.class,id));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM team_events WHERE team_id=?",Integer.class,id));assertNotEquals(id,create(c));}
    @Test void duplicateActiveTeamAndConcurrentCreationHaveOneWinner() throws Exception {var c=account();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{Callable<Integer> task=()->{start.await();return create(c,body(),key()).statusCode();};var a=pool.submit(task);var b=pool.submit(task);start.countDown();assertEquals(List.of(200,409),java.util.stream.Stream.of(a.get(),b.get()).sorted().toList());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM teams WHERE scope_id=?",Integer.class,scope));}finally{pool.shutdownNow();}}
    @Test void invalidFieldsVersionsCapacityDeadlineAndQueryRejected() throws Exception {var c=account();for(var e:Map.<String,Object>of("eligibilityAcknowledged",false,"name"," ","capacity",6,"recruitmentDeadline",NOW.toString(),"actorId",c.user).entrySet()){var b=body();b.put(e.getKey(),e.getValue());assertEquals(400,create(c,b,key()).statusCode(),e.getKey());}var b=body();b.put("expectedCompetitionRevisionId",revision+1);assertEquals(409,create(c,b,key()).statusCode());assertEquals(400,c.send("GET","/me/teams?page=1&page=2",null,false,null).statusCode());assertEquals(400,create(c,body(),"bad").statusCode());}
    @Test void hiddenIndividualClosedSuspendedAndEndedCompetitionsRejected() throws Exception {var c=account();for(String state:List.of("UNPUBLISHED","SUSPENDED","ARCHIVED")){db.update("UPDATE competition_scopes SET publication_status=? WHERE id=?",state,scope);assertEquals(404,create(c,body(),key()).statusCode());}db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);for(String progress:List.of("ENDED","CANCELLED")){db.update("UPDATE competition_revisions SET event_progress=? WHERE id=?",progress,revision);assertEquals(409,create(c,body(),key()).statusCode());}db.update("UPDATE competition_revisions SET event_progress='UNREPORTED',entry_mode='INDIVIDUAL',min_members=1,max_members=1 WHERE id=?",revision);assertEquals(409,create(c,body(),key()).statusCode());}
    @Test void createNotificationFailureRollsBackEveryFact() throws Exception {var c=account();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled team notification failure")).doCallRealMethod().when(target).publishTeam(eq(c.user),eq(scope),eq(revision),anyLong(),eq(1L),eq(false));String k=key();assertEquals(500,create(c,body(),k).statusCode());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM teams WHERE scope_id=?",Integer.class,scope));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=?",Integer.class,c.user));create(c,body(),k);}
    @Test void staleDissolveCannotReleaseActiveTeam() throws Exception {var c=account();long id=create(c);assertEquals(409,c.send("POST","/me/teams/"+id+"/dissolve",Map.of("expectedVersion",2,"reason","旧状态"),true,key()).statusCode());assertEquals(1,data(c.send("GET","/me/teams/"+id,null,false,null)).get("memberCount").asInt());}
}
