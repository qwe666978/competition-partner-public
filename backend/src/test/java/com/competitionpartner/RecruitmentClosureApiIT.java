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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.util.AopTestUtils;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real HTTP/MySQL with deliberately synthetic accounts and competition source fixtures. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
 "app.auth-rate-limit.security-actions-per-minute=1000","app.teams.actions-per-minute=1000"})
class RecruitmentClosureApiIT {
    static final Instant NOW=Instant.parse("2026-11-12T06:00:00Z");
    static final String PASSWORD="Recruitment-close-isolated-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notifications;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    Client captain,reviewer,applicant;
    long series,event,scope,revision,team,javaSkill;

    String closePath(){return "/me/teams/"+team+"/close-recruitment";}
    Map<String,Object> closeBody()throws Exception {return Map.of("expectedVersion",detail().get("version").asLong(),"reason","当前合作人数已足，暂停招募（合成演示）");}
    JsonNode detail()throws Exception{return data(captain.send("GET","/me/teams/"+team,null,false,null));}
    HttpResponse<String> close(Object body,String key)throws Exception{return captain.send("POST",closePath(),body,true,key);}
    int count(String sql,Object...args){return db.queryForObject(sql,Integer.class,args);}
    HttpResponse<String> apply(Client candidate)throws Exception{return candidate.send("POST","/teams/"+team+"/applications",Map.of("expectedRecruitmentVersion",3,"positionCode","DESIGN","message","合成申请","eligibilityAcknowledged",true),true,key());}
    long join()throws Exception {
        long request=data(apply(applicant)).get("id").asLong();
        data(captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成批准","eligibilityAcknowledged",true),true,key()));
        return db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,applicant.user);
    }
    long invite(Client candidate)throws Exception {
        data(candidate.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",true),true,null));
        return data(captain.send("POST","/me/teams/"+team+"/invitations",Map.of("targetUserId",candidate.user,"expectedRecruitmentVersion",3,"positionCode","DESIGN","message","合成邀请","eligibilityAcknowledged",true),true,key())).get("id").asLong();
    }
    Map<String,Object> acceptBody(){return Map.of("expectedVersion",1,"expectedRecruitmentVersion",3,"reason","明确接受合成邀请","eligibilityAcknowledged",true,"confirmed",true);}
    Map<String,Object> approvalBody(){return Map.of("expectedVersion",2,"reason","自动化夹具，不是实际运营审查","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true));}
    String status(){return db.queryForObject("SELECT recruitment_status FROM teams WHERE id=?",String.class,team);}
    String noticeKey(long version){return "team-recruitment-close:"+team+":"+version;}

    @Test void defaultsOpenThenClosesPublicRecruitmentWithoutEndingMembersOrApproval()throws Exception {
        long membership=join(),approved=db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team);
        assertEquals("OPEN",detail().get("recruitmentStatus").asText());
        assertEquals(200,captain.send("GET","/teams/"+team,null,false,null).statusCode());
        var receipt=data(close(closeBody(),key()));assertEquals("CLOSED",receipt.get("recruitmentStatus").asText());assertEquals(6,receipt.get("version").asLong());
        assertEquals("ACTIVE",detail().get("lifecycle").asText());assertEquals(2,detail().get("memberCount").asInt());
        assertEquals("CLOSED",detail().get("recruitmentStatus").asText());assertEquals(approved,db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team));
        assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
        assertEquals(0,data(captain.send("GET","/competitions/"+scope+"/teams",null,false,null)).get("total").asInt());
        assertEquals(200,applicant.send("GET","/me/teams/"+team+"/members",null,false,null).statusCode());
        assertEquals("ACTIVE",data(applicant.send("GET","/me/team-memberships/"+membership,null,false,null)).get("state").asText());
        assertEquals(0,count("SELECT COUNT(*) FROM team_memberships WHERE team_id=? AND left_at IS NOT NULL",team));
        assertEquals(2,count("SELECT COUNT(*) FROM notifications WHERE event_key=?",noticeKey(6)));
        assertEquals("PUBLISHED",db.queryForObject("SELECT publication_status FROM competition_scopes WHERE id=?",String.class,scope));
    }
    @Test void retainsPendingIntentsButBlocksBothJoinEntrancesAndNewRequests()throws Exception {
        long request=data(apply(applicant)).get("id").asLong();var invited=account();skill(invited);long invitation=invite(invited);
        data(close(closeBody(),key()));
        assertEquals(2,count("SELECT COUNT(*) FROM pending_team_requests WHERE team_id=?",team));
        assertEquals(2,count("SELECT COUNT(*) FROM team_requests WHERE team_id=? AND state='PENDING'",team));
        var denied=captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","关闭后不能批准","eligibilityAcknowledged",true),true,key());
        assertEquals(409,denied.statusCode());assertEquals("RECRUITMENT_CLOSED",json.readTree(denied.body()).get("code").asText());
        var accepted=invited.send("POST","/me/team-invitations/"+invitation+"/accept",acceptBody(),true,key());assertEquals(409,accepted.statusCode());assertEquals("RECRUITMENT_CLOSED",json.readTree(accepted.body()).get("code").asText());
        var candidate=account();skill(candidate);assertEquals(404,apply(candidate).statusCode());
        data(candidate.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",true),true,null));
        assertEquals(404,captain.send("POST","/me/teams/"+team+"/invitations",Map.of("targetUserId",candidate.user,"expectedRecruitmentVersion",3,"positionCode","DESIGN","message","关闭后不能邀请","eligibilityAcknowledged",true),true,key()).statusCode());
        assertEquals(1,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
        assertEquals(3,count("SELECT COUNT(*) FROM notifications WHERE event_key=?",noticeKey(5)));
        assertFalse(data(applicant.send("GET","/me/team-applications/"+request,null,false,null)).get("recruitmentAvailable").asBoolean());
    }
    @Test void pendingApplicantCanWithdrawAndInviteeCanRejectAfterClosure()throws Exception {
        long request=data(apply(applicant)).get("id").asLong();var invited=account();skill(invited);long invitation=invite(invited);data(close(closeBody(),key()));
        data(applicant.send("POST","/me/team-applications/"+request+"/withdraw",Map.of("expectedVersion",1,"reason","本人结束意向"),true,key()));
        data(invited.send("POST","/me/team-invitations/"+invitation+"/reject",Map.of("expectedVersion",1,"reason","本人拒绝"),true,key()));
        assertEquals(0,count("SELECT COUNT(*) FROM pending_team_requests WHERE team_id=?",team));assertEquals("CLOSED",status());
    }
    @Test void captainMayRejectPendingApplicationWithoutReopening()throws Exception {
        long request=data(apply(applicant)).get("id").asLong();data(close(closeBody(),key()));
        data(captain.send("POST","/me/teams/"+team+"/applications/"+request+"/reject",Map.of("expectedVersion",1,"reason","结束待处理申请"),true,key()));
        assertEquals("CLOSED",status());assertEquals("REJECTED",db.queryForObject("SELECT state FROM team_requests WHERE id=?",String.class,request));
    }
    @Test void existingMemberMayExitAndCaptainMayDissolveClosedTeam()throws Exception {
        long membership=join();data(close(closeBody(),key()));
        data(applicant.send("POST","/me/team-memberships/"+membership+"/leave",Map.of("expectedTeamVersion",6,"reasonCode","OTHER"),true,key()));
        assertEquals(1,detail().get("memberCount").asInt());assertEquals("CLOSED",status());
        data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",7,"reason","结束合成团队"),true,key()));
        assertEquals("DISSOLVED",detail().get("lifecycle").asText());assertEquals("CLOSED",status());
        assertEquals(0,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void onlyCurrentCaptainWithSessionAndCsrfCanClose()throws Exception {
        join();var body=closeBody();var guest=new Client();guest.token();assertEquals(401,guest.send("POST",closePath(),body,true,key()).statusCode());
        assertEquals(403,captain.send("POST",closePath(),body,false,key()).statusCode());
        for(var other:List.of(applicant,reviewer,account("ADMIN")))assertEquals(404,other.send("POST",closePath(),body,true,key()).statusCode());
        assertEquals("OPEN",status());
    }
    @Test void rejectsStaleVersionIllegalBodyAndKeyWithoutChangingState()throws Exception {
        assertEquals(409,close(Map.of("expectedVersion",3,"reason","旧版本"),key()).statusCode());
        for(String reason:List.of(" ","长".repeat(801)))assertEquals(400,close(Map.of("expectedVersion",4,"reason",reason),key()).statusCode());
        for(String k:new String[]{null,"short","a".repeat(101)})assertEquals(400,close(closeBody(),k).statusCode());
        var body=new HashMap<>(closeBody());body.put("actorId",captain.user);assertEquals(400,close(body,key()).statusCode());
        body=new HashMap<>(closeBody());body.put("recruitmentStatus","OPEN");assertEquals(400,close(body,key()).statusCode());
        assertEquals(400,captain.send("POST",closePath()+"?role=ADMIN",closeBody(),true,key()).statusCode());assertEquals("OPEN",status());
    }
    @Test void sameKeyReplayAndConcurrentReplayCloseExactlyOnce()throws Exception {
        var body=closeBody();String k=key();assertEquals(List.of(200,200),race(()->close(body,k).statusCode(),()->close(body,k).statusCode()));
        data(close(body,k));assertEquals(1,count("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='RECRUIT_CLOSED'",team));
        assertEquals(1,count("SELECT COUNT(*) FROM notifications WHERE event_key=?",noticeKey(5)));
        assertEquals(409,close(Map.of("expectedVersion",4,"reason","改变正文"),k).statusCode());assertEquals(409,close(closeBody(),key()).statusCode());
        data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",5,"reason","结束合成团队"),true,key()));
        data(close(body,k));assertEquals("DISSOLVED",detail().get("lifecycle").asText());assertEquals(6,detail().get("version").asLong());
        assertEquals(409,close(closeBody(),key()).statusCode());
    }
    @Test void differentKeysCompeteWithOneWinner()throws Exception {
        var body=closeBody();assertEquals(List.of(200,409),race(()->close(body,key()).statusCode(),()->close(body,key()).statusCode()).stream().sorted().toList());
        assertEquals("CLOSED",status());assertEquals(5,detail().get("version").asLong());
    }
    @Test void lastNotificationFailureRollsBackStatusVersionAuditAndOtherNotices()throws Exception {
        join();var candidate=account();skill(candidate);invite(candidate);
        NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled closure notice failure")).doCallRealMethod().when(target).publishRecruitmentClosure(candidate.user,scope,revision,team,6);
        var body=closeBody();String k=key();assertEquals(500,close(body,k).statusCode());
        assertEquals("OPEN",status());assertEquals(5,detail().get("version").asLong());assertEquals(2,detail().get("memberCount").asInt());
        assertEquals(0,count("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='RECRUIT_CLOSED'",team));assertEquals(0,count("SELECT COUNT(*) FROM notifications WHERE event_key=?",noticeKey(6)));
        assertEquals(0,count("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_RECRUITMENT_CLOSE'",captain.user));
        data(close(body,k));assertEquals("CLOSED",status());assertEquals(3,count("SELECT COUNT(*) FROM notifications WHERE event_key=?",noticeKey(6)));
    }
    @Test void closureRacingInvitationAcceptanceCannotAdmitAfterClosed()throws Exception {
        long id=invite(applicant);var body=closeBody();var results=race(()->close(body,key()).statusCode(),()->applicant.send("POST","/me/team-invitations/"+id+"/accept",acceptBody(),true,key()).statusCode());
        assertEquals(List.of(200,409),results.stream().sorted().toList());
        assertEquals(results.get(0)==200?1:2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void closureRacingApplicationApprovalHasOneWinner()throws Exception {
        long id=data(apply(applicant)).get("id").asLong();var body=closeBody();var results=race(()->close(body,key()).statusCode(),()->captain.send("POST","/me/teams/"+team+"/applications/"+id+"/approve",Map.of("expectedVersion",1,"reason","明确批准","eligibilityAcknowledged",true),true,key()).statusCode());
        assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(results.get(0)==200?1:2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void closureRacingNewApplicationNeverCreatesMembers()throws Exception {
        var body=closeBody();var results=race(()->close(body,key()).statusCode(),()->apply(applicant).statusCode());
        assertEquals(200,results.get(0));assertTrue(Set.of(200,404).contains(results.get(1)));assertEquals("CLOSED",status());
        assertEquals(1,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));assertEquals(results.get(1)==200?1:0,count("SELECT COUNT(*) FROM pending_team_requests WHERE team_id=?",team));
    }
    @Test void archiveExpiryAndBlockDoNotPreventClosureOfExistingTeam()throws Exception {
        join();data(applicant.send("PUT","/me/blocks/"+captain.user,null,true,null));db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(7200));
        data(close(closeBody(),key()));assertEquals("CLOSED",status());assertEquals("ACTIVE",detail().get("lifecycle").asText());assertEquals(2,detail().get("memberCount").asInt());
    }
    @Test void transferAndFreshReviewDoNotReopenClosedRecruitment()throws Exception {
        long member=join();data(close(closeBody(),key()));var original=captain;
        long transfer=data(captain.send("POST","/me/teams/"+team+"/captain-transfers",Map.of("expectedTeamVersion",6,"targetMembershipId",member,"message","合成交接"),true,key())).get("id").asLong();
        data(applicant.send("POST","/me/captain-transfers/"+transfer+"/accept",Map.of("expectedVersion",1,"expectedTeamVersion",6,"reason","明确接任","confirmed",true),true,key()));
        captain=applicant;assertEquals("CLOSED",status());assertEquals(404,original.send("POST",closePath(),Map.of("expectedVersion",7,"reason","旧队长越权"),true,key()).statusCode());
        long sub=data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",7,"eligibilityAcknowledged",true),true,key())).get("id").asLong();
        data(reviewer.send("POST","/admin/team-recruitment-submissions/"+sub+"/claim",Map.of("expectedVersion",1),true,key()));
        data(reviewer.send("POST","/admin/team-recruitment-submissions/"+sub+"/approve",approvalBody(),true,key()));
        assertEquals("CLOSED",status());assertEquals("APPROVED",detail().get("reviewStatus").asText());assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
    }
    @Test void closeWhileClaimedKeepsTaskButStaleApprovalMustFail()throws Exception {
        // Create another private team with a real pending review, rather than rewriting an approved fixture.
        var owner=account();team=prepared(owner,NOW.plusSeconds(1800));captain=owner;
        long sub=data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key())).get("id").asLong();
        data(reviewer.send("POST","/admin/team-recruitment-submissions/"+sub+"/claim",Map.of("expectedVersion",1),true,key()));
        data(close(closeBody(),key()));assertEquals("PENDING",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,sub));
        assertEquals(409,reviewer.send("POST","/admin/team-recruitment-submissions/"+sub+"/approve",approvalBody(),true,key()).statusCode());
        assertEquals(1,count("SELECT COUNT(*) FROM notifications WHERE event_key=? AND recipient_id=?",noticeKey(4),reviewer.user));
        data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions/"+sub+"/withdraw",Map.of("expectedVersion",4,"reason","读取新版本后重提"),true,key()));
        long next=data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",5,"eligibilityAcknowledged",true),true,key())).get("id").asLong();
        data(reviewer.send("POST","/admin/team-recruitment-submissions/"+next+"/claim",Map.of("expectedVersion",1),true,key()));data(reviewer.send("POST","/admin/team-recruitment-submissions/"+next+"/approve",approvalBody(),true,key()));
        assertEquals("CLOSED",status());assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
    }
    @Test void schemaRejectsUnknownSwitchAndOpenApiKeepsDistinctCloseContract()throws Exception {
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE teams SET recruitment_status='AUTO' WHERE id=?",team));
        var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());
        var spec=json.readTree(response.body());assertTrue(spec.get("paths").has("/api/v1/me/teams/{id}/close-recruitment"));
        var fields=spec.get("components").get("schemas").get("TeamRecruitmentClose").get("properties");assertTrue(fields.has("expectedVersion"));assertTrue(fields.has("reason"));assertFalse(fields.has("actorId"));
    }

    String key(){return UUID.randomUUID().toString();}
    JsonNode data(HttpResponse<String> r){assertTrue(r.statusCode()==200 || r.statusCode()==201,r.body());return json.readTree(r.body()).get("data");}
    void skill(Client c){db.update("INSERT INTO user_skills(user_id,skill_id,level) VALUES(?,?,3)",c.user,javaSkill);}
    List<Integer> race(Callable<Integer> a,Callable<Integer> b)throws Exception{var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);try{var x=pool.submit(()->{start.await();return a.call();});var y=pool.submit(()->{start.await();return b.call();});start.countDown();return List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS));}finally{pool.shutdownNow();}}
    class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();long user;String csrf;
        HttpResponse<String> send(String method,String path,Object body,boolean token,String key)throws Exception{
            var r=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(20));if(token && csrf!=null)r.header("X-CSRF-TOKEN",csrf);if(key!=null)r.header("Idempotency-Key",key);if(body!=null)r.header("Content-Type","application/json");
            return http.send(r.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        void token()throws Exception{csrf=data(send("GET","/auth/csrf",null,false,null)).get("token").asText();}
    }
    Client account(String...roles)throws Exception{var c=new Client();c.token();String email="closure-"+key()+"@example.invalid";c.user=data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化关闭招募演示","ageBand","ADULT"),true,null)).get("id").asLong();users.add(c.user);for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true,null));c.token();return c;}
    long insert(String sql,Object...args){var holder=new GeneratedKeyHolder();db.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s;},holder);return holder.getKey().longValue();}
    long prepared(Client owner,Instant deadline)throws Exception {
        var content=Map.of("expectedCompetitionRevisionId",revision,"name","申请事务演示团队（非真实）","goal","仅测试申请，不代表报名或资格核验","capacity",3,"recruitmentDeadline",deadline.toString(),"eligibilityAcknowledged",true);
        long id=data(owner.send("POST","/competitions/"+scope+"/teams",content,true,key())).get("id").asLong();
        data(owner.send("PUT","/me/teams/"+id+"/recruitment-draft",Map.of("expectedVersion",1,"content",content,"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(
            Map.of("code","DEV","title","开发岗位","targetCount",1,"skills",List.of()),Map.of("code","DESIGN","title","设计岗位","targetCount",2,"skills",List.of(Map.of("skillId",javaSkill,"requiredLevel",3,"importance",2,"hardRequired",true))))),true,key()));
        return id;
    }
    long ready(Client owner,Instant deadline)throws Exception {
        long id=prepared(owner,deadline);
        long submission=data(owner.send("POST","/me/teams/"+id+"/recruitment-submissions",Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key())).get("id").asLong();
        String review="/admin/team-recruitment-submissions/"+submission;data(reviewer.send("POST",review+"/claim",Map.of("expectedVersion",1),true,key()));
        data(reviewer.send("POST",review+"/approve",Map.of("expectedVersion",2,"reason","自动化夹具，不是实际运营审查","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key()));return id;
    }
    @BeforeEach void fixture()throws Exception {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));when(clock.instant()).thenReturn(NOW);when(clock.millis()).thenReturn(NOW.toEpochMilli());when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        captain=account();reviewer=account("MODERATOR");applicant=account();javaSkill=db.queryForObject("SELECT id FROM skills WHERE code='JAVA'",Long.class);skill(applicant);
        series=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,'自动化关闭招募系列（非真实）','演示，非主办方')",captain.user);
        event=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'test','非真实届次')",series,captain.user);
        scope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,captain.user);
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化关闭招募赛事（非真实）','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,captain.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);team=ready(captain,NOW.plusSeconds(1800));
    }
    @AfterEach void cleanup(){
        if(scope!=0){String t="SELECT id FROM teams WHERE scope_id="+scope;
            db.update("DELETE e FROM captain_transfer_events e JOIN captain_transfers r ON r.id=e.transfer_id WHERE r.scope_id=?",scope);db.update("DELETE FROM captain_transfers WHERE scope_id=?",scope);
            db.update("DELETE e FROM team_request_events e JOIN team_requests r ON r.id=e.request_id WHERE r.scope_id=?",scope);db.update("DELETE p FROM pending_team_requests p JOIN team_requests r ON r.id=p.request_id WHERE r.scope_id=?",scope);db.update("DELETE FROM team_requests WHERE scope_id=?",scope);
            db.update("UPDATE teams SET approved_submission_id=NULL WHERE scope_id=?",scope);db.update("DELETE FROM notifications WHERE scope_id=?",scope);
            db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions r ON r.id=e.submission_id WHERE r.scope_id=?",scope);
            db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.scope_id=?",scope);db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+t+")");db.update("DELETE FROM team_recruitment_submissions WHERE scope_id=?",scope);
            db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);db.update("DELETE FROM team_events WHERE team_id IN ("+t+")");db.update("DELETE FROM team_draft_events WHERE team_id IN ("+t+")");
            db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+t+")");db.update("DELETE FROM team_positions WHERE team_id IN ("+t+")");db.update("DELETE FROM team_revisions WHERE team_id IN ("+t+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
            db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);db.update("DELETE FROM competition_scopes WHERE id=?",scope);db.update("DELETE FROM competition_events WHERE id=?",event);db.update("DELETE FROM competition_series WHERE id=?",series);
        }
        for(long user:users)db.update("DELETE FROM user_blocks WHERE owner_user_id=? OR target_user_id=?",user,user);
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
}
