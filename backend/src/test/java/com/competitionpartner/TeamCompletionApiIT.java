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
class TeamCompletionApiIT {
    static final Instant NOW=Instant.parse("2026-11-12T06:00:00Z");
    static final String PASSWORD="Invitation-isolated-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notifications;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    Client captain,reviewer,applicant;
    long series,event,scope,revision,team,javaSkill;

    Map<String,Object> body()throws Exception {
        return Map.of("expectedVersion",data(captain.send("GET","/me/teams/"+team,null,false,null)).get("version").asLong(),"reason","结束合成合作，保留历史","confirmed",true);
    }
    HttpResponse<String> complete(Object body,String key)throws Exception {
        return captain.send("POST","/me/teams/"+team+"/complete",body,true,key);
    }
    HttpResponse<String> apply(Client candidate,long target)throws Exception {
        return candidate.send("POST","/teams/"+target+"/applications",Map.of("expectedRecruitmentVersion",3,"positionCode","DESIGN","message","主动申请合成演示","eligibilityAcknowledged",true),true,key());
    }
    long join()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();
        data(captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成批准","eligibilityAcknowledged",true),true,key()));
        return db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,applicant.user);
    }
    long invite(Client candidate)throws Exception {
        data(candidate.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",true),true,null));
        return data(captain.send("POST","/me/teams/"+team+"/invitations",Map.of("targetUserId",candidate.user,"expectedRecruitmentVersion",3,"positionCode","DESIGN","message","合成邀请","eligibilityAcknowledged",true),true,key())).get("id").asLong();
    }
    long transfer(long membership)throws Exception {
        return data(captain.send("POST","/me/teams/"+team+"/captain-transfers",Map.of("expectedTeamVersion",5,"targetMembershipId",membership,"message","合成转让"),true,key())).get("id").asLong();
    }
    int count(String sql,Object...args){return db.queryForObject(sql,Integer.class,args);}
    void ended(int members) {
        assertEquals("COMPLETED",db.queryForObject("SELECT lifecycle FROM teams WHERE id=?",String.class,team));
        assertEquals(0,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
        assertEquals(members,count("SELECT COUNT(*) FROM team_memberships WHERE team_id=? AND end_action='ENDED' AND left_at IS NOT NULL",team));
        assertEquals(members,count("SELECT COUNT(*) FROM notifications WHERE kind='TEAM_COMPLETED' AND scope_id=?",scope));
    }
    @Test void completesAllCurrentMembersButKeepsHistoryAndPrivateViews()throws Exception {
        long membership=join();data(complete(body(),key()));ended(2);
        assertEquals("ENDED",data(applicant.send("GET","/me/team-memberships/"+membership,null,false,null)).get("state").asText());
        assertEquals(404,applicant.send("GET","/me/teams/"+team+"/members",null,false,null).statusCode());
        assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
        assertNotEquals(team,ready(applicant,NOW.plusSeconds(1800)));
    }
    @Test void leavesPreviouslyExitedHistoryUnchanged()throws Exception {
        long membership=join();
        data(applicant.send("POST","/me/team-memberships/"+membership+"/leave",Map.of("expectedTeamVersion",5,"reasonCode","OTHER"),true,key()));
        data(complete(body(),key()));
        assertEquals("EXITED",db.queryForObject("SELECT end_action FROM team_memberships WHERE id=?",String.class,membership));
        assertEquals("OTHER: 其他个人原因",db.queryForObject("SELECT end_reason FROM team_memberships WHERE id=?",String.class,membership));
        assertEquals(1,count("SELECT COUNT(*) FROM notifications WHERE kind='TEAM_COMPLETED' AND scope_id=?",scope));
    }
    @Test void invalidatesBothRequestDirectionsAndTransferWithoutErasingAcceptedHistory()throws Exception {
        long membership=join(),transfer=transfer(membership);
        var first=account();skill(first);var second=account();skill(second);
        long apply=data(apply(first,team)).get("id").asLong(),invite=invite(second);
        data(complete(body(),key()));ended(2);
        assertEquals(0,count("SELECT COUNT(*) FROM pending_team_requests WHERE team_id=?",team));
        assertEquals(2,count("SELECT COUNT(*) FROM team_requests WHERE team_id=? AND state='INVALIDATED'",team));
        assertEquals(1,count("SELECT COUNT(*) FROM team_requests WHERE team_id=? AND state='ACCEPTED'",team));
        assertEquals(2,count("SELECT COUNT(*) FROM team_request_events WHERE request_id IN (?,?) AND action='INVALIDATED'",apply,invite));
        assertEquals(2,count("SELECT COUNT(*) FROM notifications WHERE event_key=?","team-application:"+apply+":INVALIDATED"));
        assertEquals(2,count("SELECT COUNT(*) FROM notifications WHERE event_key=?","team-invitation:"+invite+":INVALIDATED"));
        assertTrue(db.queryForObject("SELECT body FROM notifications WHERE event_key=? LIMIT 1",String.class,"team-application:"+apply+":INVALIDATED").contains("完成"));
        assertEquals("INVALIDATED",db.queryForObject("SELECT state FROM captain_transfers WHERE id=?",String.class,transfer));
        assertEquals(1,count("SELECT COUNT(*) FROM captain_transfer_events WHERE transfer_id=? AND action='INVALIDATED'",transfer));
        assertEquals(2,count("SELECT COUNT(*) FROM notifications WHERE event_key=?","captain-transfer:"+transfer+":INVALIDATED"));
        assertEquals(409,second.send("POST","/me/team-invitations/"+invite+"/accept",Map.of("expectedVersion",1,"expectedRecruitmentVersion",3,"reason","旧请求","confirmed",true,"eligibilityAcknowledged",true),true,key()).statusCode());
    }
    @Test void pendingClaimIsCancelledAndReviewerNotified()throws Exception {
        long membership=join(),handover=transfer(membership);
        data(applicant.send("POST","/me/captain-transfers/"+handover+"/accept",Map.of("expectedVersion",1,"expectedTeamVersion",5,"reason","明确接任","confirmed",true),true,key()));
        var original=captain;captain=applicant;
        long submission=data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",6,"eligibilityAcknowledged",true),true,key())).get("id").asLong();
        data(reviewer.send("POST","/admin/team-recruitment-submissions/"+submission+"/claim",Map.of("expectedVersion",1),true,key()));
        data(complete(body(),key()));ended(2);
        assertEquals("CANCELLED",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,submission));
        assertEquals(1,count("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND event_key=?",reviewer.user,"team-submission:"+submission+":CANCELLED"));
        assertEquals(404,reviewer.send("GET","/admin/team-recruitment-submissions/"+submission,null,false,null).statusCode());
        assertEquals(404,original.send("POST","/me/teams/"+team+"/complete",Map.of("expectedVersion",7,"reason","旧队长越权","confirmed",true),true,key()).statusCode());
    }
    @Test void onlyCurrentCaptainAndCsrfProtectedSessionMayDissolve()throws Exception {
        join();var body=body();var guest=new Client();guest.token();
        assertEquals(401,guest.send("POST","/me/teams/"+team+"/complete",body,true,key()).statusCode());
        assertEquals(403,captain.send("POST","/me/teams/"+team+"/complete",body,false,key()).statusCode());
        for(var other:List.of(applicant,reviewer,account("ADMIN")))
            assertEquals(404,other.send("POST","/me/teams/"+team+"/complete",body,true,key()).statusCode());
        assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void rejectsStaleVersionBlankLongReasonUnknownActorAndMissingKey()throws Exception {
        join();assertEquals(409,complete(Map.of("expectedVersion",4,"reason","旧版本","confirmed",true),key()).statusCode());
        for(String reason:List.of(" ","长".repeat(801)))assertEquals(400,complete(Map.of("expectedVersion",5,"reason",reason,"confirmed",true),key()).statusCode());
        var body=new HashMap<>(body());body.put("actorId",captain.user);assertEquals(400,complete(body,key()).statusCode());
        assertEquals(400,complete(body(),null).statusCode());
        assertEquals(400,captain.send("POST","/me/teams/"+team+"/complete?role=ADMIN",body(),true,key()).statusCode());
        assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void sameKeyReplayAndConcurrencyDoNotDuplicateEndOrNotifications()throws Exception {
        join();var body=body();String k=key();
        assertEquals(List.of(200,200),race(()->complete(body,k).statusCode(),()->complete(body,k).statusCode()));
        data(complete(body,k));ended(2);
        assertEquals(1,count("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='COMPLETED'",team));
        assertEquals(409,complete(Map.of("expectedVersion",5,"reason","换正文","confirmed",true),k).statusCode());
        assertEquals(409,complete(body,key()).statusCode());
        long newTeam=ready(captain,NOW.plusSeconds(1800));
        data(complete(body,k));
        assertEquals(1,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",newTeam));
    }
    @Test void differentKeysRaceHasOneWinner()throws Exception {
        join();var body=body();assertEquals(List.of(200,409),race(()->complete(body,key()).statusCode(),()->complete(body,key()).statusCode()).stream().sorted().toList());ended(2);
    }
    @Test void completesFullThreePersonTeamAndNotifiesEachMemberExactlyOnce()throws Exception {
        join();var third=account();skill(third);long request=data(apply(third,team)).get("id").asLong();
        data(captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成第三成员","eligibilityAcknowledged",true),true,key()));
        data(complete(body(),key()));ended(3);
        assertEquals(3,count("SELECT COUNT(DISTINCT recipient_id) FROM notifications WHERE scope_id=? AND kind='TEAM_COMPLETED'",scope));
        assertEquals("PUBLISHED",db.queryForObject("SELECT publication_status FROM competition_scopes WHERE id=?",String.class,scope));
    }
    @Test void archivedExpiredAndBlockedContextDoesNotTrapExistingMembers()throws Exception {
        join();data(applicant.send("PUT","/me/blocks/"+captain.user,null,true,null));
        db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",applicant.user);
        when(clock.instant()).thenReturn(NOW.plusSeconds(7200));data(complete(body(),key()));ended(2);
    }
    @Test void inconsistentActiveOccupationFailsClosedWithoutEndingTeam()throws Exception {
        join();db.update("DELETE FROM active_memberships WHERE team_id=? AND user_id=?",team,applicant.user);
        assertEquals(409,complete(body(),key()).statusCode());
        assertEquals("ACTIVE",db.queryForObject("SELECT lifecycle FROM teams WHERE id=?",String.class,team));
        assertEquals(1,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
        assertEquals(0,count("SELECT COUNT(*) FROM team_memberships WHERE team_id=? AND left_at IS NOT NULL",team));
        assertEquals(0,count("SELECT COUNT(*) FROM notifications WHERE kind='TEAM_COMPLETED' AND scope_id=?",scope));
    }
    @Test void lateMemberNotificationFailureRollsBackAllRelatedWritesAndAllowsSameKeyRetry()throws Exception {
        long membership=join(),transfer=transfer(membership);var candidate=account();skill(candidate);long invite=invite(candidate);
        NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled late member notification failure")).doCallRealMethod().when(target)
            .publishTeamCompletion(applicant.user,scope,revision,team,6);
        var body=body();String k=key();assertEquals(500,complete(body,k).statusCode());
        assertEquals("ACTIVE",db.queryForObject("SELECT lifecycle FROM teams WHERE id=?",String.class,team));
        assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
        assertEquals(0,count("SELECT COUNT(*) FROM team_memberships WHERE team_id=? AND left_at IS NOT NULL",team));
        assertEquals("PENDING",db.queryForObject("SELECT state FROM team_requests WHERE id=?",String.class,invite));
        assertEquals("PENDING",db.queryForObject("SELECT state FROM captain_transfers WHERE id=?",String.class,transfer));
        assertEquals(1,count("SELECT COUNT(*) FROM pending_team_requests WHERE team_id=?",team));
        assertEquals(0,count("SELECT COUNT(*) FROM notifications WHERE kind='TEAM_COMPLETED' AND scope_id=?",scope));
        assertEquals(0,count("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='COMPLETED'",team));
        assertEquals(0,count("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_COMPLETE'",captain.user));
        data(complete(body,k));ended(2);
    }
    @Test void requestNotificationFailureRollsBackBeforeMembershipNotifications()throws Exception {
        join();var candidate=account();skill(candidate);long invitation=invite(candidate);
        NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled request notice failure")).doCallRealMethod().when(target)
            .publishCompletedRequest(candidate.user,scope,revision,team,invitation,true,false);
        var body=body();String k=key();assertEquals(500,complete(body,k).statusCode());
        assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
        assertEquals("PENDING",db.queryForObject("SELECT state FROM team_requests WHERE id=?",String.class,invitation));
        data(complete(body,k));ended(2);
    }
    @Test void completionAndInvitationAcceptCannotLeaveActiveMembershipInEndedTeam()throws Exception {
        long invitation=invite(applicant);var body=body();
        var result=race(()->complete(body,key()).statusCode(),()->applicant.send("POST","/me/team-invitations/"+invitation+"/accept",Map.of("expectedVersion",1,"expectedRecruitmentVersion",3,"reason","明确接受","confirmed",true,"eligibilityAcknowledged",true),true,key()).statusCode());
        assertEquals(List.of(200,409),result.stream().sorted().toList());
        if(result.get(0)==200)ended(1);else{assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));data(complete(body(),key()));ended(2);}
    }
    @Test void completionAndExitSerializeWithoutOverwritingExitHistory()throws Exception {
        long membership=join();var body=body();
        var result=race(()->complete(body,key()).statusCode(),()->applicant.send("POST","/me/team-memberships/"+membership+"/leave",Map.of("expectedTeamVersion",5,"reasonCode","OTHER"),true,key()).statusCode());
        assertEquals(List.of(200,409),result.stream().sorted().toList());
        if(result.get(0)!=200)data(complete(body(),key()));
        assertEquals(0,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
        assertEquals(result.get(0)==200?"ENDED":"EXITED",db.queryForObject("SELECT end_action FROM team_memberships WHERE id=?",String.class,membership));
    }
    @Test void completionAndCaptainAcceptanceNeverAllowOldCaptainToEndNewCaptainsTeam()throws Exception {
        long membership=join(),transfer=transfer(membership);var body=body();
        var result=race(()->complete(body,key()).statusCode(),()->applicant.send("POST","/me/captain-transfers/"+transfer+"/accept",Map.of("expectedVersion",1,"expectedTeamVersion",5,"reason","明确接任","confirmed",true),true,key()).statusCode());
        assertEquals(1,result.stream().filter(x->x==200).count());
        assertTrue(result.stream().allMatch(x->Set.of(200,404,409).contains(x)),result.toString());
        if(result.get(0)==200)ended(2);else{assertEquals(applicant.user,db.queryForObject("SELECT captain_id FROM teams WHERE id=?",Long.class,team));assertEquals("ACTIVE",db.queryForObject("SELECT lifecycle FROM teams WHERE id=?",String.class,team));}
    }

    @Test void requiresExplicitTrueConfirmationAndRejectsForgedLifecycle()throws Exception {
        join();
        for(Object value:List.of(false,"true",1)) {
            var b=new HashMap<>(body());b.put("confirmed",value);
            assertEquals(400,complete(b,key()).statusCode());
        }
        var missing=new HashMap<>(body());missing.remove("confirmed");assertEquals(400,complete(missing,key()).statusCode());
        missing.put("confirmed",null);assertEquals(400,complete(missing,key()).statusCode());
        var forged=new HashMap<>(body());forged.put("lifecycle","COMPLETED");assertEquals(400,complete(forged,key()).statusCode());
        assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void completionAndDissolutionAreDistinctIrreversibleOutcomes()throws Exception {
        join();var b=body();data(complete(b,key()));ended(2);
        assertEquals("CLOSED",db.queryForObject("SELECT recruitment_status FROM teams WHERE id=?",String.class,team));
        assertEquals(409,captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",6,"reason","不能改成解散"),true,key()).statusCode());
        assertEquals(0,count("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='DISSOLVED'",team));
        assertEquals(0,count("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind='TEAM_DISSOLVED'",scope));
        String notice=db.queryForObject("SELECT body FROM notifications WHERE scope_id=? AND kind='TEAM_COMPLETED' LIMIT 1",String.class,scope);
        assertTrue(notice.contains("不是官方参赛或获奖证明"));assertTrue(notice.contains("不自动取得评价资格"));
        assertEquals("COMPLETED",data(captain.send("GET","/me/teams/"+team,null,false,null)).get("lifecycle").asText());
    }
    @Test void dissolvedTeamCannotBeCompleted()throws Exception {
        data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",4,"reason","合成解散"),true,key()));
        assertEquals(409,complete(body(),key()).statusCode());
        assertEquals("DISSOLVED",db.queryForObject("SELECT lifecycle FROM teams WHERE id=?",String.class,team));
        assertEquals(0,count("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='COMPLETED'",team));
    }
    @Test void competingTerminalActionsHaveOneWinner()throws Exception {
        join();var b=body();
        var r=race(()->complete(b,key()).statusCode(),()->captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",5,"reason","合成解散"),true,key()).statusCode());
        assertEquals(List.of(200,409),r.stream().sorted().toList());
        assertEquals(1,count("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action IN ('COMPLETED','DISSOLVED')",team));
        assertEquals(0,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void closedRecruitmentCanStillCompleteButClosureCannotChangeCompletedTeam()throws Exception {
        join();data(captain.send("POST","/me/teams/"+team+"/close-recruitment",Map.of("expectedVersion",5,"reason","合成关闭"),true,key()));
        data(complete(body(),key()));ended(2);
        assertEquals(409,captain.send("POST","/me/teams/"+team+"/close-recruitment",Map.of("expectedVersion",7,"reason","不能再修改"),true,key()).statusCode());
    }
    @Test void databaseRejectsMalformedTerminalStateAndBlankCompletionEvent()throws Exception {
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE teams SET lifecycle='COMPLETED' WHERE id=?",team));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE teams SET lifecycle='UNKNOWN',ended_at=?,end_reason='合成' WHERE id=?",Timestamp.from(NOW),team));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_events(team_id,actor_id,action,version,reason) VALUES(?,?,'COMPLETED',99,' ')",team,captain.user));
        data(complete(body(),key()));ended(1);
    }
    @Test void openApiUsesDedicatedStrictCompletionSchema()throws Exception {
        var r=captain.http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,r.statusCode());var spec=json.readTree(r.body());
        String schema=spec.at("/paths/~1api~1v1~1me~1teams~1{id}~1complete/post/requestBody/content/application~1json/schema/$ref").asText();
        assertEquals("#/components/schemas/TeamCompletion",schema);
        assertTrue(spec.at("/components/schemas/TeamCompletion/properties").has("confirmed"));
        assertFalse(spec.at("/components/schemas/Dissolve/properties").has("confirmed"));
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
    Client account(String...roles)throws Exception{var c=new Client();c.token();String email="invitation-"+key()+"@example.invalid";c.user=data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化邀请演示","ageBand","ADULT"),true,null)).get("id").asLong();users.add(c.user);for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true,null));c.token();return c;}
    long insert(String sql,Object...args){var holder=new GeneratedKeyHolder();db.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s;},holder);return holder.getKey().longValue();}
    long ready(Client owner,Instant deadline)throws Exception {
        var content=Map.of("expectedCompetitionRevisionId",revision,"name","申请事务演示团队（非真实）","goal","仅测试申请，不代表报名或资格核验","capacity",3,"recruitmentDeadline",deadline.toString(),"eligibilityAcknowledged",true);
        long id=data(owner.send("POST","/competitions/"+scope+"/teams",content,true,key())).get("id").asLong();
        data(owner.send("PUT","/me/teams/"+id+"/recruitment-draft",Map.of("expectedVersion",1,"content",content,"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(
            Map.of("code","DEV","title","开发岗位","targetCount",1,"skills",List.of()),Map.of("code","DESIGN","title","设计岗位","targetCount",2,"skills",List.of(Map.of("skillId",javaSkill,"requiredLevel",3,"importance",2,"hardRequired",true))))),true,key()));
        long submission=data(owner.send("POST","/me/teams/"+id+"/recruitment-submissions",Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key())).get("id").asLong();
        String review="/admin/team-recruitment-submissions/"+submission;data(reviewer.send("POST",review+"/claim",Map.of("expectedVersion",1),true,key()));
        data(reviewer.send("POST",review+"/approve",Map.of("expectedVersion",2,"reason","自动化夹具，不是实际运营审查","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key()));return id;
    }
    @BeforeEach void fixture()throws Exception {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));when(clock.instant()).thenReturn(NOW);when(clock.millis()).thenReturn(NOW.toEpochMilli());when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        captain=account();reviewer=account("MODERATOR");applicant=account();javaSkill=db.queryForObject("SELECT id FROM skills WHERE code='JAVA'",Long.class);skill(applicant);
        series=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,'自动化邀请系列（非真实）','演示，非主办方')",captain.user);
        event=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'test','非真实届次')",series,captain.user);
        scope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,captain.user);
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化邀请赛事（非真实）','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,captain.user,Timestamp.from(NOW.plusSeconds(3600)));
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
