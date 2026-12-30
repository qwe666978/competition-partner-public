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
class TeamInvitationApiIT {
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

    JsonNode myTeamSummary(Client client) throws Exception {
        var summary=data(client.send("GET","/me/team-summary",null,false,null));
        assertEquals(3,summary.size());
        for(String key:List.of("managedTeams","pendingApplications","receivedPendingInvitations"))
            assertTrue(summary.get(key).isIntegralNumber());
        return summary;
    }

    @Test void teamSummaryCountsOnlyIncomingPendingInvitationsAndNeverReturnsText() throws Exception {
        assertEquals(401,new Client().send("GET","/me/team-summary",null,false,null).statusCode());
        assertEquals(400,applicant.send("GET","/me/team-summary?actorId="+captain.user,null,false,null).statusCode());
        long id=createInvitation();
        assertEquals(1,myTeamSummary(captain).get("managedTeams").asLong());
        assertEquals(0,myTeamSummary(captain).get("receivedPendingInvitations").asLong());
        assertEquals(1,myTeamSummary(applicant).get("receivedPendingInvitations").asLong());
        assertEquals(0,myTeamSummary(applicant).get("managedTeams").asLong());
        accept(id,key());
        assertEquals(0,myTeamSummary(applicant).get("receivedPendingInvitations").asLong());
    }

    @Test void teamSummaryKeepsApplicationsSeparateAndIncludesExpiredPendingRecords() throws Exception {
        data(apply(applicant,team));
        assertEquals(1,myTeamSummary(applicant).get("pendingApplications").asLong());
        assertEquals(0,myTeamSummary(applicant).get("receivedPendingInvitations").asLong());
        assertEquals(0,myTeamSummary(captain).get("pendingApplications").asLong());
        when(clock.instant()).thenReturn(NOW.plusSeconds(3600));
        assertEquals(1,myTeamSummary(applicant).get("pendingApplications").asLong());
    }

    Map<String,Object> acceptBody(){return new HashMap<>(Map.of("expectedVersion",1,"expectedRecruitmentVersion",3,"reason","明确接受（合成演示）","eligibilityAcknowledged",true,"confirmed",true));}
    JsonNode accept(long id,String k)throws Exception{return data(applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,k));}
    @Test void acceptingBindsOneMembershipAndNotifiesBothParties()throws Exception{long id=createInvitation();accept(id,key());assertEquals(2,members());assertEquals(0,pending());assertEquals("ACCEPTED",view(applicant,id).get("state").asText());assertEquals(2,notices(id,"ACCEPTED"));assertEquals(applicant.user,db.queryForObject("SELECT closed_by FROM team_requests WHERE id=?",Long.class,id));assertNotNull(db.queryForObject("SELECT accepted_membership_id FROM team_requests WHERE id=?",Long.class,id));}
    @Test void acceptRequiresRecipientCsrfAndBothConfirmations()throws Exception{long id=createInvitation();for(var actor:List.of(captain,reviewer,account("ADMIN")))assertEquals(404,actor.send("POST",invitation(id)+"/accept",acceptBody(),true,key()).statusCode());assertEquals(403,applicant.send("POST",invitation(id)+"/accept",acceptBody(),false,key()).statusCode());for(String f:List.of("confirmed","eligibilityAcknowledged")){var b=acceptBody();b.put(f,false);assertEquals(400,applicant.send("POST",invitation(id)+"/accept",b,true,key()).statusCode());}assertEquals(1,members());}
    @Test void acceptReplayWorksAfterOptOutAndBlockButNotChangedBody()throws Exception{long id=createInvitation();disable(applicant);String k=key();var first=accept(id,k);data(applicant.send("PUT","/me/blocks/"+captain.user,null,true,null));assertEquals(first,accept(id,k));var b=acceptBody();b.put("reason","另一请求");assertCode(applicant.send("POST",invitation(id)+"/accept",b,true,k),409,"IDEMPOTENCY_CONFLICT");assertEquals(2,members());}
    @Test void acceptChecksSnapshotDeadlineAndCaptainStatus()throws Exception{long id=createInvitation();var b=acceptBody();b.put("expectedRecruitmentVersion",2);assertCode(applicant.send("POST",invitation(id)+"/accept",b,true,key()),409,"RECRUITMENT_CHANGED");db.update("UPDATE users SET status='DISABLED' WHERE id=?",captain.user);assertCode(applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,key()),409,"INTERACTION_UNAVAILABLE");db.update("UPDATE users SET status='ACTIVE' WHERE id=?",captain.user);when(clock.instant()).thenReturn(NOW.plusSeconds(1800));assertCode(applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,key()),409,"APPLICATION_EXPIRED");}
    @Test void acceptChecksBlockArchiveAndCurrentHardSkills()throws Exception{long id=createInvitation();data(captain.send("PUT","/me/blocks/"+applicant.user,null,true,null));assertCode(applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,key()),409,"INTERACTION_UNAVAILABLE");data(captain.send("DELETE","/me/blocks/"+applicant.user,null,true,null));db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);assertCode(applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,key()),409,"RECRUITMENT_UNAVAILABLE");db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);db.update("DELETE FROM user_skills WHERE user_id=?",applicant.user);assertCode(applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,key()),409,"SKILL_REQUIREMENTS_NOT_MET");}
    @Test void acceptNotificationFailureRollsBackAllWrites()throws Exception{long id=createInvitation();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled accept failure")).doCallRealMethod().when(target).publishTeamInvitation(applicant.user,scope,revision,id,"ACCEPTED");String k=key();assertEquals(500,applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,k).statusCode());assertEquals(1,members());assertEquals(1,pending());assertEquals("PENDING",view(applicant,id).get("state").asText());assertEquals(0,notices(id,"ACCEPTED"));accept(id,k);}
    @Test void acceptSameKeyConcurrencyCreatesOneMember()throws Exception{long id=createInvitation();String k=key();assertEquals(List.of(200,200),race(()->applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,k).statusCode(),()->applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,k).statusCode()));assertEquals(2,members());assertEquals(2,notices(id,"ACCEPTED"));}
    @Test void acceptAndWithdrawHaveOneTerminalWinner()throws Exception{long id=createInvitation();var r=race(()->applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,key()).statusCode(),()->captain.send("POST",invitation(id)+"/withdraw",closeBody(),true,key()).statusCode());assertEquals(List.of(200,409),r.stream().sorted().toList());}
    @Test void acceptInvalidatesOwnOtherApplications()throws Exception{long id=createInvitation();var other=account();long otherTeam=ready(other,NOW.plusSeconds(1800));long applied=data(apply(applicant,otherTeam)).get("id").asLong();accept(id,key());assertEquals("INVALIDATED",db.queryForObject("SELECT state FROM team_requests WHERE id=?",String.class,applied));}
    @Test void finalSeatRaceAcrossBothJoinEntrancesAdmitsExactlyOne()throws Exception{var first=account();skill(first);approve(captain,team,data(apply(first,team)).get("id").asLong(),key());long id=createInvitation();var competitor=account();skill(competitor);long applied=data(apply(competitor,team)).get("id").asLong();var r=race(()->applicant.send("POST",invitation(id)+"/accept",acceptBody(),true,key()).statusCode(),()->captain.send("POST","/me/teams/"+team+"/applications/"+applied+"/approve",Map.of("expectedVersion",1,"reason","最后席位合成验证","eligibilityAcknowledged",true),true,key()).statusCode());assertEquals(List.of(200,409),r.stream().sorted().toList());assertEquals(3,members());}
    String invitations(){return "/me/teams/"+team+"/invitations";}
    String invitation(long id){return "/me/team-invitations/"+id;}
    Map<String,Object> inviteBody(){return new HashMap<>(Map.of("targetUserId",applicant.user,"expectedRecruitmentVersion",3,"positionCode","DESIGN","message","邀请演示，非真实资格证明","eligibilityAcknowledged",true));}
    Map<String,Object> closeBody(){return Map.of("expectedVersion",1,"reason","主动结束演示邀请");}
    JsonNode invite(String k)throws Exception{return data(captain.send("POST",invitations(),inviteBody(),true,k));}
    JsonNode view(Client c,long id)throws Exception{return data(c.send("GET",invitation(id),null,true,null));}
    void enable(Client c)throws Exception{var setting=data(c.send("GET","/me/invitation-settings",null,true,null));data(c.send("PUT","/me/invitation-settings",Map.of("expectedVersion",setting.get("version").asLong(),"enabled",true),true,null));}
    void disable(Client c)throws Exception{var setting=data(c.send("GET","/me/invitation-settings",null,true,null));data(c.send("PUT","/me/invitation-settings",Map.of("expectedVersion",setting.get("version").asLong(),"enabled",false),true,null));}
    long createInvitation()throws Exception{enable(applicant);return invite(key()).get("id").asLong();}
    int pending(){return db.queryForObject("SELECT COUNT(*) FROM pending_team_requests WHERE team_id=?",Integer.class,team);}
    int members(){return db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,team);}
    int notices(long id,String state){return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_key=?",Integer.class,"team-invitation:"+id+":"+state);}
    void assertCode(HttpResponse<String> response,int status,String code){assertEquals(status,response.statusCode(),response.body());assertEquals(code,json.readTree(response.body()).get("code").asText());}
    HttpResponse<String> apply(Client candidate,long target)throws Exception{return candidate.send("POST","/teams/"+target+"/applications",Map.of("expectedRecruitmentVersion",3,"positionCode","DESIGN","message","主动申请合成演示","eligibilityAcknowledged",true),true,key());}
    JsonNode approve(Client owner,long target,long request,String k)throws Exception{return data(owner.send("POST","/me/teams/"+target+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成演示批准","eligibilityAcknowledged",true),true,k));}

    @Test void defaultsAreOffAndIndependentOfPrivateProfileAndDiscoverability() throws Exception {
        var setting=data(applicant.send("GET","/me/invitation-settings",null,true,null));assertFalse(setting.get("enabled").asBoolean());assertEquals(0,setting.get("version").asInt());
        assertCode(captain.send("POST",invitations(),inviteBody(),true,key()),404,"NOT_FOUND");enable(applicant);
        var me=data(applicant.send("GET","/me",null,true,null));assertEquals("PRIVATE",me.get("visibility").asText());assertFalse(me.get("discoverable").asBoolean());assertEquals(0,me.get("version").asInt());assertEquals(0,pending());
    }
    @Test void invitationSettingRequiresOwnSessionCsrfStrictBodyAndVersion() throws Exception {
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET","/me/invitation-settings",null,true,null).statusCode());
        assertEquals(403,applicant.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",true),false,null).statusCode());
        assertEquals(400,applicant.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",true,"userId",captain.user),true,null).statusCode());
        assertEquals(400,applicant.send("GET","/me/invitation-settings?userId="+captain.user,null,true,null).statusCode());enable(applicant);
        assertCode(applicant.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",false),true,null),409,"INVITATION_SETTINGS_CHANGED");assertFalse(data(captain.send("GET","/me/invitation-settings",null,true,null)).get("enabled").asBoolean());
    }
    @Test void underageSettingCannotBeEnabledButCanBeTurnedOff() throws Exception {
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",applicant.user);
        assertCode(applicant.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",true),true,null),403,"AGE_FLOW_UNAVAILABLE");
        assertFalse(data(applicant.send("GET","/me/invitation-settings",null,true,null)).get("enabled").asBoolean());
        assertFalse(data(applicant.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",false),true,null)).get("enabled").asBoolean());
    }
    @Test void concurrentSettingChangesHaveExactlyOneVersionWinner() throws Exception {
        var results=race(()->applicant.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",true),true,null).statusCode(),()->applicant.send("PUT","/me/invitation-settings",Map.of("expectedVersion",0,"enabled",false),true,null).statusCode());
        assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(1,data(applicant.send("GET","/me/invitation-settings",null,true,null)).get("version").asInt());
    }
    @Test void creationBindsReviewedPositionAndDeadlineWithoutOccupyingMembership() throws Exception {
        long id=createInvitation();var item=view(applicant,id);assertEquals("PENDING",item.get("state").asText());assertEquals(captain.user,item.get("inviterId").asLong());assertEquals(applicant.user,item.get("targetUserId").asLong());assertEquals(3,item.get("recruitmentVersion").asInt());assertEquals("DESIGN",item.get("positionCode").asText());assertEquals(NOW.plusSeconds(1800),Instant.parse(item.get("expiresAt").asText()));assertTrue(item.get("recruitmentAvailable").asBoolean());assertFalse(item.has("email"));assertEquals(1,members());assertEquals(1,pending());assertEquals(2,notices(id,"PENDING"));assertEquals(4,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,team));
    }
    @Test void onlyCurrentCaptainCanInviteAndSelfInvitationIsRejected() throws Exception {
        enable(applicant);for(var actor:List.of(applicant,reviewer,account("ADMIN")))assertEquals(404,actor.send("POST",invitations(),inviteBody(),true,key()).statusCode());var self=inviteBody();self.put("targetUserId",captain.user);assertCode(captain.send("POST",invitations(),self,true,key()),409,"SELF_INVITATION");assertEquals(0,pending());
    }
    @Test void privateReadsDoNotGrantAdminOrUnrelatedUsersAccess() throws Exception {
        long id=createInvitation();for(var actor:List.of(reviewer,account("ADMIN"),account())){assertEquals(404,actor.send("GET",invitation(id),null,true,null).statusCode());assertEquals(0,data(actor.send("GET","/me/team-invitations",null,true,null)).get("total").asInt());}assertEquals(view(captain,id),view(applicant,id));assertEquals(1,data(applicant.send("GET","/me/team-invitations?page=1&size=1",null,true,null)).get("total").asInt());assertEquals(0,data(applicant.send("GET","/me/team-invitations?page=2&size=1",null,true,null)).get("items").size());
    }
    @Test void csrfKeysQueryAndBodyCannotBeBypassed() throws Exception {
        enable(applicant);var guest=new Client();guest.token();assertEquals(401,guest.send("POST",invitations(),inviteBody(),true,key()).statusCode());assertEquals(403,captain.send("POST",invitations(),inviteBody(),false,key()).statusCode());assertEquals(400,captain.send("POST",invitations(),inviteBody(),true,null).statusCode());var body=inviteBody();body.put("actorId",captain.user);assertEquals(400,captain.send("POST",invitations(),body,true,key()).statusCode());body=inviteBody();body.put("message","长".repeat(801));assertEquals(400,captain.send("POST",invitations(),body,true,key()).statusCode());body=inviteBody();body.put("eligibilityAcknowledged",false);assertEquals(400,captain.send("POST",invitations(),body,true,key()).statusCode());assertEquals(400,captain.send("GET","/me/team-invitations?size=51",null,true,null).statusCode());assertEquals(400,captain.send("GET","/me/team-invitations?page=1&page=2",null,true,null).statusCode());assertEquals(400,captain.send("POST",invitations()+"?role=ADMIN",inviteBody(),true,key()).statusCode());
    }
    @Test void missingDisabledAndInactiveTargetsHaveTheSamePublicFailure() throws Exception {
        var disabled=captain.send("POST",invitations(),inviteBody(),true,key());var body=inviteBody();body.put("targetUserId",Long.MAX_VALUE);var absent=captain.send("POST",invitations(),body,true,key());enable(applicant);db.update("UPDATE users SET status='DISABLED' WHERE id=?",applicant.user);var inactive=captain.send("POST",invitations(),inviteBody(),true,key());for(var result:List.of(disabled,absent,inactive)){assertCode(result,404,"NOT_FOUND");assertEquals(json.readTree(disabled.body()).get("message"),json.readTree(result.body()).get("message"));}assertEquals(0,pending());
    }
    @Test void guardedUnderageTargetCannotReceiveInvitation() throws Exception {
        enable(applicant);db.update("UPDATE users SET age_band='TEEN' WHERE id=?",applicant.user);assertCode(captain.send("POST",invitations(),inviteBody(),true,key()),403,"AGE_FLOW_UNAVAILABLE");assertEquals(0,pending());
    }
    @Test void eitherBlockDirectionStopsNewInvitations() throws Exception {
        enable(applicant);data(applicant.send("PUT","/me/blocks/"+captain.user,null,true,null));assertCode(captain.send("POST",invitations(),inviteBody(),true,key()),409,"INTERACTION_UNAVAILABLE");data(applicant.send("DELETE","/me/blocks/"+captain.user,null,true,null));data(captain.send("PUT","/me/blocks/"+applicant.user,null,true,null));assertCode(captain.send("POST",invitations(),inviteBody(),true,key()),409,"INTERACTION_UNAVAILABLE");
    }
    @Test void replayRetainsReceiptAfterSettingBlockAndSourceChanges() throws Exception {
        enable(applicant);String k=key();var first=invite(k);disable(applicant);data(applicant.send("PUT","/me/blocks/"+captain.user,null,true,null));db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);assertEquals(first,invite(k));var changed=inviteBody();changed.put("message","不同请求");assertCode(captain.send("POST",invitations(),changed,true,k),409,"IDEMPOTENCY_CONFLICT");assertEquals(2,notices(first.get("id").asLong(),"PENDING"));
    }
    @Test void duplicatePendingAndReviewedVersionPositionAndSkillsAreChecked() throws Exception {
        enable(applicant);var body=inviteBody();body.put("expectedRecruitmentVersion",2);assertCode(captain.send("POST",invitations(),body,true,key()),409,"RECRUITMENT_CHANGED");body=inviteBody();body.put("positionCode","MISSING");assertCode(captain.send("POST",invitations(),body,true,key()),409,"POSITION_UNAVAILABLE");db.update("DELETE FROM user_skills WHERE user_id=?",applicant.user);assertCode(captain.send("POST",invitations(),inviteBody(),true,key()),409,"SKILL_REQUIREMENTS_NOT_MET");skill(applicant);invite(key());assertCode(captain.send("POST",invitations(),inviteBody(),true,key()),409,"TEAM_REQUEST_PENDING");assertEquals(1,pending());
    }
    @Test void unreviewedArchivedOrExpiredRecruitmentCannotCreateInvitation() throws Exception {
        enable(applicant);long approved=db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team);db.update("UPDATE teams SET approved_submission_id=NULL WHERE id=?",team);assertEquals(404,captain.send("POST",invitations(),inviteBody(),true,key()).statusCode());db.update("UPDATE teams SET approved_submission_id=? WHERE id=?",approved,team);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);assertEquals(404,captain.send("POST",invitations(),inviteBody(),true,key()).statusCode());db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(1800));assertEquals(404,captain.send("POST",invitations(),inviteBody(),true,key()).statusCode());assertEquals(0,pending());
    }
    @Test void applicationAndInvitationShareOnePendingSlotInBothDirections() throws Exception {
        enable(applicant);long applied=data(apply(applicant,team)).get("id").asLong();assertCode(captain.send("POST",invitations(),inviteBody(),true,key()),409,"TEAM_REQUEST_PENDING");data(applicant.send("POST","/me/team-applications/"+applied+"/withdraw",closeBody(),true,key()));long id=invite(key()).get("id").asLong();assertCode(apply(applicant,team),409,"APPLICATION_PENDING");assertThrows(org.springframework.dao.DuplicateKeyException.class,()->db.update("INSERT INTO pending_team_requests(team_id,applicant_id,request_id) VALUES(?,?,?)",team,applicant.user,id));
    }
    @Test void applicationEndpointsCannotReadApproveRejectOrWithdrawAnInvitation() throws Exception {
        long id=createInvitation();assertEquals(0,data(applicant.send("GET","/me/team-applications",null,true,null)).get("total").asInt());assertEquals(0,data(captain.send("GET","/me/teams/"+team+"/applications",null,true,null)).get("total").asInt());assertEquals(404,applicant.send("GET","/me/team-applications/"+id,null,true,null).statusCode());assertEquals(404,applicant.send("POST","/me/team-applications/"+id+"/withdraw",closeBody(),true,key()).statusCode());for(String op:List.of("reject","approve")){var body=new HashMap<>(closeBody());if(op.equals("approve"))body.put("eligibilityAcknowledged",true);assertEquals(404,captain.send("POST","/me/teams/"+team+"/applications/"+id+"/"+op,body,true,key()).statusCode());}assertEquals("PENDING",view(applicant,id).get("state").asText());assertEquals(1,members());
    }
    @Test void invitationEndpointsCannotReadOrCloseAnApplication() throws Exception {
        long id=data(apply(applicant,team)).get("id").asLong();assertEquals(404,applicant.send("GET",invitation(id),null,true,null).statusCode());assertEquals(404,applicant.send("POST",invitation(id)+"/reject",closeBody(),true,key()).statusCode());assertEquals(0,data(captain.send("GET","/me/team-invitations",null,true,null)).get("total").asInt());
    }
    @Test void recipientRejectAndOriginWithdrawalHaveStrictRolesAndStableReceipts() throws Exception {
        long id=createInvitation();assertEquals(404,applicant.send("POST",invitation(id)+"/withdraw",closeBody(),true,key()).statusCode());assertEquals(404,captain.send("POST",invitation(id)+"/reject",closeBody(),true,key()).statusCode());assertEquals(403,applicant.send("POST",invitation(id)+"/reject",closeBody(),false,key()).statusCode());String k=key();var receipt=data(applicant.send("POST",invitation(id)+"/reject",closeBody(),true,k));assertEquals(receipt,data(applicant.send("POST",invitation(id)+"/reject",closeBody(),true,k)));assertCode(applicant.send("POST",invitation(id)+"/reject",closeBody(),true,key()),409,"INVITATION_CHANGED");assertEquals(2,notices(id,"REJECTED"));long next=invite(key()).get("id").asLong();assertEquals("WITHDRAWN",data(captain.send("POST",invitation(next)+"/withdraw",closeBody(),true,key())).get("state").asText());assertEquals(0,pending());
    }
    @Test void closingRemainsAvailableAfterOptOutBlockArchiveAndExpiry() throws Exception {
        long id=createInvitation();disable(applicant);data(applicant.send("PUT","/me/blocks/"+captain.user,null,true,null));db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(1800));var item=view(applicant,id);assertTrue(item.get("deadlinePassed").asBoolean());assertFalse(item.get("recruitmentAvailable").asBoolean());assertEquals("PENDING",item.get("state").asText());assertEquals("REJECTED",data(applicant.send("POST",invitation(id)+"/reject",closeBody(),true,key())).get("state").asText());assertEquals(0,pending());assertEquals(1,members());
    }
    @Test void dissolutionAlreadyInvalidatesInvitationAndDoesNotAllowSecondTerminalAction() throws Exception {
        long id=createInvitation();data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",4,"reason","合成结束"),true,key()));
        assertEquals("INVALIDATED",view(applicant,id).get("state").asText());assertEquals(0,pending());assertEquals(0,members());assertEquals(2,notices(id,"INVALIDATED"));
        assertCode(applicant.send("POST",invitation(id)+"/reject",closeBody(),true,key()),409,"INVITATION_CHANGED");
    }
    @Test void pendingInvitationCannotBeAcceptedWithoutRequiredConfirmation() throws Exception {
        long id=createInvitation();assertEquals(400,applicant.send("POST",invitation(id)+"/accept",Map.of("expectedVersion",1,"confirmed",true),true,key()).statusCode());assertEquals(1,members());assertEquals("PENDING",view(applicant,id).get("state").asText());
    }
    @Test void creationNotificationFailureRollsBackEveryWriteAndSameKeyCanRetry() throws Exception {
        enable(applicant);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled invite notice failure")).doCallRealMethod().when(target).publishTeamInvitation(eq(applicant.user),eq(scope),eq(revision),anyLong(),eq("PENDING"));String k=key();assertEquals(500,captain.send("POST",invitations(),inviteBody(),true,k).statusCode());assertEquals(0,pending());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_requests WHERE team_id=?",Integer.class,team));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind='TEAM_INVITATION_PENDING'",Integer.class,scope));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_INVITATION_CREATE'",Integer.class,captain.user));invite(k);
    }
    @Test void closeNotificationFailureRollsBackStateSlotAuditAndReceipt() throws Exception {
        long id=createInvitation();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled reject notice failure")).doCallRealMethod().when(target).publishTeamInvitation(applicant.user,scope,revision,id,"REJECTED");String k=key();assertEquals(500,applicant.send("POST",invitation(id)+"/reject",closeBody(),true,k).statusCode());assertEquals("PENDING",view(applicant,id).get("state").asText());assertEquals(1,pending());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",Integer.class,id));assertEquals(0,notices(id,"REJECTED"));assertEquals("REJECTED",data(applicant.send("POST",invitation(id)+"/reject",closeBody(),true,k)).get("state").asText());
    }
    @Test void sameKeyConcurrentCreationHasOneIntentAndTwoMatchingReceipts() throws Exception {
        enable(applicant);String k=key();assertEquals(List.of(200,200),race(()->captain.send("POST",invitations(),inviteBody(),true,k).statusCode(),()->captain.send("POST",invitations(),inviteBody(),true,k).statusCode()));assertEquals(1,pending());assertEquals(1,members());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_requests WHERE team_id=?",Integer.class,team));
    }
    @Test void applicationRacingInvitationCannotOccupyTwoPendingSlots() throws Exception {
        enable(applicant);var result=race(()->captain.send("POST",invitations(),inviteBody(),true,key()).statusCode(),()->apply(applicant,team).statusCode());assertEquals(List.of(200,409),result.stream().sorted().toList());assertEquals(1,pending());assertEquals(1,members());
    }
    @Test void optOutRacingCreationSerializesAndDoesNotSilentlyCancelExistingIntent() throws Exception {
        enable(applicant);var result=race(()->captain.send("POST",invitations(),inviteBody(),true,key()).statusCode(),()->applicant.send("PUT","/me/invitation-settings",Map.of("expectedVersion",1,"enabled",false),true,null).statusCode());assertTrue(Set.of(200,404).contains(result.get(0)));assertEquals(200,result.get(1));assertEquals(result.get(0)==200?1:0,pending());assertEquals(404,captain.send("POST",invitations(),inviteBody(),true,key()).statusCode());
    }
    @Test void blockRacingCreationSerializesWithoutDeadlock() throws Exception {
        enable(applicant);var result=race(()->captain.send("POST",invitations(),inviteBody(),true,key()).statusCode(),()->applicant.send("PUT","/me/blocks/"+captain.user,null,true,null).statusCode());assertTrue(Set.of(200,409).contains(result.get(0)));assertEquals(200,result.get(1));assertCode(captain.send("POST",invitations(),inviteBody(),true,key()),409,"INTERACTION_UNAVAILABLE");
    }
    @Test void approvalElsewhereInvalidatesInvitationAndUsesInvitationNotifications() throws Exception {
        long invitation=createInvitation();var other=account();long otherTeam=ready(other,NOW.plusSeconds(1800));long request=data(apply(applicant,otherTeam)).get("id").asLong();approve(other,otherTeam,request,key());assertEquals("INVALIDATED",view(applicant,invitation).get("state").asText());assertEquals(0,pending());assertEquals(2,notices(invitation,"INVALIDATED"));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_key=?",Integer.class,"team-application:"+invitation+":INVALIDATED"));assertEquals(1,members());
    }
    @Test void invitationInvalidationFailureAlsoRollsBackTheOtherTeamsJoin() throws Exception {
        long invitation=createInvitation();var other=account();long otherTeam=ready(other,NOW.plusSeconds(1800));long request=data(apply(applicant,otherTeam)).get("id").asLong();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled invalidation failure")).doCallRealMethod().when(target).publishTeamInvitation(applicant.user,scope,revision,invitation,"INVALIDATED");String k=key();assertEquals(500,other.send("POST","/me/teams/"+otherTeam+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成演示批准","eligibilityAcknowledged",true),true,k).statusCode());assertEquals("PENDING",view(applicant,invitation).get("state").asText());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE user_id=?",Integer.class,applicant.user));assertEquals("PENDING",db.queryForObject("SELECT state FROM team_requests WHERE id=?",String.class,request));approve(other,otherTeam,request,k);assertEquals("INVALIDATED",view(applicant,invitation).get("state").asText());
    }
    @Test void newCaptainCanWithdrawOldInvitationAndOriginalParticipantsKeepHistory() throws Exception {
        var candidate=account();skill(candidate);enable(candidate);var body=inviteBody();body.put("targetUserId",candidate.user);long invitation=data(captain.send("POST",invitations(),body,true,key())).get("id").asLong();long request=data(apply(applicant,team)).get("id").asLong();approve(captain,team,request,key());long membership=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,applicant.user);long transfer=data(captain.send("POST","/me/teams/"+team+"/captain-transfers",Map.of("expectedTeamVersion",5,"targetMembershipId",membership,"message","合成交接"),true,key())).get("id").asLong();data(applicant.send("POST","/me/captain-transfers/"+transfer+"/accept",Map.of("expectedVersion",1,"expectedTeamVersion",5,"reason","明确接任","confirmed",true),true,key()));assertCode(candidate.send("POST",invitation(invitation)+"/accept",acceptBody(),true,key()),409,"RECRUITMENT_CHANGED");assertFalse(view(candidate,invitation).get("originalCaptainCurrent").asBoolean());assertFalse(view(candidate,invitation).get("recruitmentAvailable").asBoolean());assertEquals(view(captain,invitation),view(applicant,invitation));assertEquals("WITHDRAWN",data(applicant.send("POST",invitation(invitation)+"/withdraw",closeBody(),true,key())).get("state").asText());assertEquals(3,notices(invitation,"WITHDRAWN"));assertEquals(2,members());
    }

    JsonNode filtered(Client actor,String query)throws Exception{return data(actor.send("GET","/me/team-invitations"+query,null,false,null));}
    @Test void defaultInvitationFilterKeepsBothParticipantsAndSeparatesClosedFromPending()throws Exception {
        long closed=createInvitation();data(captain.send("POST",invitation(closed)+"/withdraw",closeBody(),true,key()));long open=createInvitation();
        for(var actor:List.of(captain,applicant)) {
            assertEquals(filtered(actor,""),filtered(actor,"?status=ALL"));assertEquals(2,filtered(actor,"?status=ALL").get("total").asInt());
            var pending=filtered(actor,"?status=PENDING");assertEquals(1,pending.get("total").asInt());assertEquals(open,pending.get("items").get(0).get("id").asLong());
            var done=filtered(actor,"?status=CLOSED");assertEquals(1,done.get("total").asInt());assertEquals(closed,done.get("items").get(0).get("id").asLong());
        }
    }
    @Test void overdueInvitationUsesExactDeadlineAndRemainsRejectableUntilExplicitlyClosed()throws Exception {
        long id=createInvitation();when(clock.instant()).thenReturn(NOW.plusSeconds(1800).minusNanos(1000));assertEquals(0,filtered(applicant,"?status=OVERDUE").get("total").asInt());
        when(clock.instant()).thenReturn(NOW.plusSeconds(1800));
        var due=filtered(applicant,"?status=OVERDUE");assertEquals(1,due.get("total").asInt());assertEquals("PENDING",due.get("items").get(0).get("state").asText());assertTrue(due.get("items").get(0).get("deadlinePassed").asBoolean());
        assertEquals(1,filtered(captain,"?status=PENDING").get("total").asInt());assertEquals(0,filtered(applicant,"?status=CLOSED").get("total").asInt());assertEquals(1,pending());
        data(applicant.send("POST",invitation(id)+"/reject",closeBody(),true,key()));assertEquals(0,filtered(applicant,"?status=OVERDUE").get("total").asInt());assertEquals(1,filtered(applicant,"?status=CLOSED").get("total").asInt());
    }
    @Test void invitationFilteringPrecedesPaginationAndCountsRemainConsistent()throws Exception {
        long open=createInvitation();var other=account();skill(other);enable(other);var body=inviteBody();body.put("targetUserId",other.user);
        long closed=data(captain.send("POST",invitations(),body,true,key())).get("id").asLong();data(captain.send("POST",invitation(closed)+"/withdraw",closeBody(),true,key()));
        var first=filtered(captain,"?status=PENDING&size=1&page=1");assertEquals(1,first.get("total").asInt());assertEquals(open,first.get("items").get(0).get("id").asLong());
        var second=filtered(captain,"?status=PENDING&size=1&page=2");assertEquals(1,second.get("total").asInt());assertTrue(second.get("items").isEmpty());
        assertEquals(closed,filtered(captain,"?status=CLOSED&size=1").get("items").get(0).get("id").asLong());assertEquals(2,filtered(captain,"?size=1&page=2").get("total").asInt());
        when(clock.instant()).thenReturn(NOW.plusSeconds(1800));assertEquals(open,filtered(captain,"?status=OVERDUE&size=1").get("items").get(0).get("id").asLong());
    }
    @Test void invitationFiltersAreParticipantScopedAndDoNotIncludeApplicationRequests()throws Exception {
        long id=createInvitation();data(captain.send("POST",invitation(id)+"/withdraw",closeBody(),true,key()));data(apply(applicant,team));
        for(var actor:List.of(reviewer,account("ADMIN"),account()))for(var status:List.of("ALL","PENDING","OVERDUE","CLOSED"))assertEquals(0,filtered(actor,"?status="+status).get("total").asInt());
        assertEquals(1,filtered(applicant,"?status=ALL").get("total").asInt());assertEquals(0,filtered(applicant,"?status=PENDING").get("total").asInt());
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET","/me/team-invitations?status=OVERDUE",null,false,null).statusCode());
    }
    @Test void suspendedSourceAndRepeatedOverdueReadsKeepInvitationHistoryWithoutWrites()throws Exception {
        long id=createInvitation();db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(1800));
        int events=db.queryForObject("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",Integer.class,id),notices=db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope);
        for(var status:List.of("ALL","PENDING","OVERDUE","CLOSED"))filtered(applicant,"?status="+status);
        var item=filtered(applicant,"?status=OVERDUE").get("items").get(0);assertEquals(id,item.get("id").asLong());assertFalse(item.get("recruitmentAvailable").asBoolean());
        assertEquals("PENDING",item.get("state").asText());assertEquals(1,item.get("version").asInt());assertEquals(1,pending());assertEquals(events,db.queryForObject("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",Integer.class,id));assertEquals(notices,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope));
    }
    @Test void invitationFiltersRejectAmbiguousUnsupportedAndMisplacedQueries()throws Exception {
        for(var query:List.of("?status=","?status=pending","?status=BAD","?status=ALL&status=CLOSED","?status=ALL&actor=1","?status=%27%20OR%201%3D1--"))assertEquals(400,applicant.send("GET","/me/team-invitations"+query,null,false,null).statusCode());
        long id=createInvitation();assertEquals(400,applicant.send("GET",invitation(id)+"?status=ALL",null,false,null).statusCode());
    }
    @Test void newCaptainFilterAccessUsesCurrentManagementWithoutLosingOriginalParticipants()throws Exception {
        var candidate=account();skill(candidate);enable(candidate);var body=inviteBody();body.put("targetUserId",candidate.user);
        long id=data(captain.send("POST",invitations(),body,true,key())).get("id").asLong();long request=data(apply(applicant,team)).get("id").asLong();approve(captain,team,request,key());
        long member=db.queryForObject("SELECT membership_id FROM active_memberships WHERE user_id=? AND team_id=?",Long.class,applicant.user,team);
        long transfer=data(captain.send("POST","/me/teams/"+team+"/captain-transfers",Map.of("expectedTeamVersion",5,"targetMembershipId",member,"message","合成筛选接任"),true,key())).get("id").asLong();
        data(applicant.send("POST","/me/captain-transfers/"+transfer+"/accept",Map.of("expectedVersion",1,"expectedTeamVersion",5,"reason","合成确认接任","confirmed",true),true,key()));
        assertEquals(1,filtered(captain,"?direction=SENT").get("total").asInt());
        assertEquals(0,filtered(captain,"?direction=MANAGED").get("total").asInt());
        assertEquals(1,filtered(applicant,"?direction=MANAGED").get("total").asInt());
        assertEquals(0,filtered(applicant,"?direction=SENT").get("total").asInt());
        assertEquals(1,filtered(candidate,"?direction=RECEIVED").get("total").asInt());
        for(var actor:List.of(captain,applicant,candidate)){assertEquals(1,filtered(actor,"?status=PENDING").get("total").asInt());assertEquals(0,filtered(actor,"?status=CLOSED").get("total").asInt());}
        data(applicant.send("POST",invitation(id)+"/withdraw",closeBody(),true,key()));for(var actor:List.of(captain,applicant,candidate))assertEquals(1,filtered(actor,"?status=CLOSED").get("total").asInt());assertEquals(0,filtered(reviewer,"?status=CLOSED").get("total").asInt());
    }
    @Test void directionUsesSessionRolesAndNeverExpandsParticipantAccess()throws Exception {
        createInvitation();
        assertEquals(filtered(applicant,""),filtered(applicant,"?direction=ALL"));
        assertEquals(1,filtered(applicant,"?direction=RECEIVED").get("total").asInt());
        assertEquals(0,filtered(applicant,"?direction=SENT").get("total").asInt());
        assertEquals(0,filtered(applicant,"?direction=MANAGED").get("total").asInt());
        for(String direction:List.of("SENT","MANAGED"))assertEquals(1,filtered(captain,"?direction="+direction).get("total").asInt());
        assertEquals(0,filtered(captain,"?direction=RECEIVED").get("total").asInt());
        for(var other:List.of(reviewer,account("ADMIN"),account()))for(String direction:List.of("ALL","RECEIVED","SENT","MANAGED"))
            assertEquals(0,filtered(other,"?direction="+direction).get("total").asInt());
        assertEquals(401,new Client().send("GET","/me/team-invitations?direction=RECEIVED",null,false,null).statusCode());
    }
    @Test void directionAndStatusFilterBeforePagingAndKeepTotalsConsistent()throws Exception {
        long first=createInvitation();var candidate=account();skill(candidate);enable(candidate);
        var body=inviteBody();body.put("targetUserId",candidate.user);
        long second=data(captain.send("POST",invitations(),body,true,key())).get("id").asLong();
        String query="?direction=SENT&status=PENDING&size=1";
        var page=filtered(captain,query);assertEquals(2,page.get("total").asInt());assertEquals(second,page.get("items").get(0).get("id").asLong());
        assertEquals(first,filtered(captain,query+"&page=2").get("items").get(0).get("id").asLong());
        var empty=filtered(captain,query+"&page=3");assertEquals(2,empty.get("total").asInt());assertTrue(empty.get("items").isEmpty());
        data(captain.send("POST",invitation(first)+"/withdraw",closeBody(),true,key()));
        assertEquals(1,filtered(captain,"?direction=MANAGED&status=CLOSED").get("total").asInt());
        assertEquals(1,filtered(captain,"?direction=SENT&status=PENDING").get("total").asInt());
        assertEquals(0,filtered(applicant,"?direction=RECEIVED&status=PENDING").get("total").asInt());
    }
    @Test void directionIsStrictAndAvailableOnlyOnTheInvitationList()throws Exception {
        long id=createInvitation();
        for(String query:List.of("?direction=","?direction=received","?direction=RECEIVED%20","?direction=BAD","?direction=ALL&direction=SENT","?direction=ALL&actorId=1","?direction=%27OR%201=1"))
            assertCode(applicant.send("GET","/me/team-invitations"+query,null,false,null),400,"INVALID_REQUEST");
        assertEquals(400,applicant.send("GET",invitation(id)+"?direction=ALL",null,false,null).statusCode());
        assertEquals(400,captain.send("POST",invitation(id)+"/withdraw?direction=SENT",closeBody(),true,key()).statusCode());
        assertEquals("PENDING",view(applicant,id).get("state").asText());
    }
    @Test void overdueDirectionReadsDoNotCloseRequestsOrWriteNotifications()throws Exception {
        long id=createInvitation();long receipts=db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class);
        int notificationCount=db.queryForObject("SELECT COUNT(*) FROM notifications",Integer.class);
        when(clock.instant()).thenReturn(NOW.plusSeconds(1800));
        var response=applicant.send("GET","/me/team-invitations?direction=RECEIVED&status=OVERDUE",null,false,null);
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertEquals(1,data(response).get("total").asInt());
        for(String direction:List.of("ALL","RECEIVED","SENT","MANAGED"))filtered(captain,"?direction="+direction+"&status=OVERDUE");
        assertEquals("PENDING",view(applicant,id).get("state").asText());assertEquals(1,pending());assertEquals(1,members());
        assertEquals(receipts,db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class));
        assertEquals(notificationCount,db.queryForObject("SELECT COUNT(*) FROM notifications",Integer.class));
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
