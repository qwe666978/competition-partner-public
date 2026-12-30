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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000","app.position-experience-draft.reads-per-minute=1000"})
class PositionExperienceDraftApiIT {
    String path(long t){return "/me/teams/"+t+"/position-experience-draft";}
    Map<String,Object> rule(String mode,Object count){var r=new LinkedHashMap<String,Object>();r.put("mode",mode);r.put("expectedCount",count);return r;}
    Map<String,Object> item(String code,String mode,Object count){return Map.of("positionCode",code,"experienceRequirement",rule(mode,count));}
    Map<String,Object> experience(long v,String mode,Object count){return Map.of("expectedVersion",v,"positions",List.of(item("DEV",mode,count)));}
    JsonNode view(Client c,long t)throws Exception{return data(c.send("GET",path(t),null,false,null));}
    JsonNode requirement(Client c,long t)throws Exception{return view(c,t).get("positions").get(0).get("experienceRequirement");}
    JsonNode frozen(Client c,long t,long id)throws Exception{return snapshot(c,t,id).get("positions").get(0).get("experienceRequirement");}
    @Test void unknownDoesNotInferLegacyTextAndThreeStatesRoundTrip()throws Exception{var c=account();long t=prepared(c);db.update("UPDATE team_positions SET requirements_text='获奖20次' WHERE team_id=?",t);assertEquals("UNKNOWN",requirement(c,t).get("mode").asText());long v=2;for(var r:List.of(rule("EXPECTED",1),rule("EXPECTED",20),rule("UNLIMITED",null),rule("UNKNOWN",null))){data(c.send("PUT",path(t),experience(v++,r.get("mode").toString(),r.get("expectedCount")),true,key()));assertEquals(json.valueToTree(r),requirement(c,t));}assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_position_experience_drafts r JOIN team_positions p ON p.id=r.position_id WHERE p.team_id=?",Integer.class,t));}
    @Test void invalidCountsTypesModesAndMissingFieldsWriteNothing()throws Exception{var c=account();long t=prepared(c);for(Object count:List.of(0,21,-1,1.5,"2",true))assertEquals(400,c.send("PUT",path(t),experience(2,"EXPECTED",count),true,key()).statusCode());for(String mode:List.of("UNKNOWN","UNLIMITED","expected","ALL"))assertEquals(400,c.send("PUT",path(t),experience(2,mode,2),true,key()).statusCode());assertEquals(400,c.send("PUT",path(t),experience(2,"EXPECTED",null),true,key()).statusCode());assertEquals(2,view(c,t).get("teamVersion").asLong());}
    @Test void onlyCurrentCaptainAndCsrfCanWrite()throws Exception{var c=account();long t=prepared(c);var m=account();member(m,t);for(var other:List.of(m,account("ADMIN"))){assertEquals(404,other.send("GET",path(t),null,false,null).statusCode());assertEquals(404,other.send("PUT",path(t),experience(2,"UNLIMITED",null),true,key()).statusCode());}assertEquals(401,new Client().send("GET",path(t),null,false,null).statusCode());assertEquals(403,c.send("PUT",path(t),experience(2,"UNLIMITED",null),false,key()).statusCode());}
    @Test void fullRoleListQueriesIdentityAndKeyAreStrict()throws Exception{var c=account();long t=prepared(c);assertEquals(400,c.send("GET",path(t)+"?userId="+c.user,null,false,null).statusCode());var b=new LinkedHashMap<>(experience(2,"UNLIMITED",null));b.put("actorId",c.user);assertEquals(400,c.send("PUT",path(t),b,true,key()).statusCode());assertEquals(400,c.send("PUT",path(t),experience(2,"UNLIMITED",null),true,null).statusCode());for(var rows:List.of(List.of(),List.of(item("OTHER","UNKNOWN",null)),List.of(item("DEV","UNKNOWN",null),item("DEV","UNLIMITED",null))))assertEquals(400,c.send("PUT",path(t),Map.of("expectedVersion",2,"positions",rows),true,key()).statusCode());}
    @Test void sameKeyReplaysOnceAndOtherContentConflicts()throws Exception{var c=account();long t=prepared(c);String k=key();var b=experience(2,"EXPECTED",3);var first=data(c.send("PUT",path(t),b,true,k));assertEquals(first,data(c.send("PUT",path(t),b,true,k)));assertEquals(409,c.send("PUT",path(t),experience(2,"UNLIMITED",null),true,k).statusCode());assertEquals(2,count("team_draft_events",t));assertEquals(409,c.send("PUT",path(t),b,true,key()).statusCode());}
    @Test void pendingReplayDoesNotChangeFrozenSnapshotAndNewSavesBlocked()throws Exception{var c=account();long t=prepared(c);String k=key();var b=experience(2,"EXPECTED",4);var receipt=data(c.send("PUT",path(t),b,true,k));long id=submitAt(c,t,3).get("id").asLong();assertEquals(receipt,data(c.send("PUT",path(t),b,true,k)));assertEquals(409,c.send("PUT",path(t),experience(4,"EXPECTED",2),true,key()).statusCode());assertEquals(4,frozen(c,t,id).get("expectedCount").asInt());}
    @Test void historicalUnknownAndAssignedReviewerReadFrozenNotDraft()throws Exception{var c=account();long t=prepared(c);long old=submitAt(c,t,2).get("id").asLong();data(c.send("POST",submissions(t)+"/"+old+"/withdraw",Map.of("expectedVersion",3,"reason","合成经验补充"),true,key()));data(c.send("PUT",path(t),experience(4,"EXPECTED",5),true,key()));assertEquals("UNKNOWN",frozen(c,t,old).get("mode").asText());long id=submitAt(c,t,5).get("id").asLong();var reviewer=account("MODERATOR");String route="/admin/team-recruitment-submissions/"+id;data(reviewer.send("POST",route+"/claim",Map.of("expectedVersion",1),true,key()));assertEquals(5,data(reviewer.send("GET",route,null,false,null)).get("snapshot").get("positions").get(0).get("experienceRequirement").get("expectedCount").asInt());assertEquals(404,account("MODERATOR").send("GET",route,null,false,null).statusCode());}
    @Test void notificationFailureRollsBackAndOriginalKeyCanRetry()throws Exception{var c=account();long t=prepared(c);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("synthetic experience fault")).doCallRealMethod().when(target).publishTeamDraft(c.user,scope,revision,t,3);String k=key();var b=experience(2,"EXPECTED",6);assertEquals(500,c.send("PUT",path(t),b,true,k).statusCode());assertEquals(2,view(c,t).get("teamVersion").asLong());assertEquals("UNKNOWN",requirement(c,t).get("mode").asText());data(c.send("PUT",path(t),b,true,k));}
    @Test void failedSubmitDoesNotLeavePartialExperienceSnapshot()throws Exception{var c=account();long t=prepared(c);data(c.send("PUT",path(t),experience(2,"EXPECTED",2),true,key()));NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("synthetic freeze fault")).doCallRealMethod().when(target).publishTeamSubmission(eq(c.user),eq(scope),eq(revision),eq(t),anyLong(),eq("PENDING"));String k=key();var b=Map.of("expectedVersion",3,"eligibilityAcknowledged",true);assertEquals(500,c.send("POST",submissions(t),b,true,k).statusCode());assertEquals(0,count("team_recruitment_submissions",t));long id=data(c.send("POST",submissions(t),b,true,k)).get("id").asLong();assertEquals(2,frozen(c,t,id).get("expectedCount").asInt());}
    @Test void concurrentSameVersionHasOneWinner()throws Exception{var c=account();long t=prepared(c);var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);try{var a=pool.submit(()->{go.await();return c.send("PUT",path(t),experience(2,"EXPECTED",2),true,key()).statusCode();});var b=pool.submit(()->{go.await();return c.send("PUT",path(t),experience(2,"EXPECTED",4),true,key()).statusCode();});go.countDown();var codes=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(3,view(c,t).get("teamVersion").asLong());}finally{pool.shutdownNow();}}
    @Test void domainStateAndMaximumVersionRejectWrites()throws Exception{var c=account();long t=prepared(c);for(String category:List.of("SPORTS","ESPORTS","OTHER")){db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",category,revision);assertEquals(400,c.send("PUT",path(t),experience(2,"UNLIMITED",null),true,key()).statusCode());}db.update("UPDATE competition_revisions SET category_code='TECHNOLOGY' WHERE id=?",revision);db.update("UPDATE teams SET version=? WHERE id=?",Long.MAX_VALUE,t);assertEquals(409,c.send("PUT",path(t),experience(Long.MAX_VALUE,"UNLIMITED",null),true,key()).statusCode());}
    @Test void experienceIsNotJoinGateAndPublicDtoDoesNotExposeIt()throws Exception{var c=account();long t=prepared(c);data(c.send("PUT",path(t),experience(2,"EXPECTED",20),true,key()));long id=submitAt(c,t,3).get("id").asLong();approve(account("MODERATOR"),id);var publicDto=data(new Client().send("GET","/teams/"+t,null,false,null));assertFalse(publicDto.toString().contains("experienceRequirement"));var a=account();long request=data(a.send("POST","/teams/"+t+"/applications",Map.of("expectedRecruitmentVersion",4,"positionCode","DEV","message","合成申请无履历","eligibilityAcknowledged",true),true,key())).get("id").asLong();data(c.send("POST","/me/teams/"+t+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成批准","eligibilityAcknowledged",true),true,key()));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,t));}
    @Test void mysqlChecksAndNoStoreProtectContract()throws Exception{var c=account();long t=prepared(c);long p=db.queryForObject("SELECT id FROM team_positions WHERE team_id=?",Long.class,t);for(var r:List.of(rule("UNKNOWN",null),rule("UNLIMITED",1),rule("EXPECTED",null),rule("EXPECTED",21)))assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_position_experience_drafts VALUES(?,?,?)",p,r.get("mode"),r.get("expectedCount")));assertTrue(c.send("GET",path(t),null,false,null).headers().firstValue("Cache-Control").orElse("").contains("no-store"));}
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
        var c=new Client();c.token();String email="position-experience-"+key()+"@example.invalid";
        c.user=Long.parseLong(data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化岗位合作方式测试","ageBand","ADULT"),true,null)).get("id").asText());users.add(c.user);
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
