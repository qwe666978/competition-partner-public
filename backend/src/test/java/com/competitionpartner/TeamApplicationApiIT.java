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
class TeamApplicationApiIT {
    static final Instant NOW=Instant.parse("2026-11-12T06:00:00Z");
    static final String PASSWORD="Application-isolated-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notifications;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    Client captain,reviewer,applicant;
    long series,event,scope,revision,team,javaSkill;

    String acceptPath(long id){return transferOwn(id)+"/accept";}
    Map<String,Object> acceptBody(){return Map.of("expectedVersion",1,"expectedTeamVersion",teamVersion(),"reason","明确接任队长（合成演示）","confirmed",true);}
    JsonNode acceptTransfer(long id,String key)throws Exception{return data(applicant.send("POST",acceptPath(id),acceptBody(),true,key));}
    long currentCaptain(){return db.queryForObject("SELECT captain_id FROM teams WHERE id=?",Long.class,team);}
    long createTransfer()throws Exception{return transfer(joinedMembership(),key()).get("id").asLong();}

    @Test void acceptanceChangesOnlyCurrentCaptainPreservesHistoryAndPositionsAndSuspendsPublicRecruitment() throws Exception {
        long id=createTransfer();var before=db.queryForList("SELECT id,user_id,position_id,role_snapshot FROM team_memberships WHERE team_id=? ORDER BY id",team);var receipt=acceptTransfer(id,key());assertEquals("ACCEPTED",receipt.get("state").asText());assertEquals(6,receipt.get("teamVersion").asInt());assertEquals(applicant.user,currentCaptain());assertEquals(before,db.queryForList("SELECT id,user_id,position_id,role_snapshot FROM team_memberships WHERE team_id=? ORDER BY id",team));assertEquals(2,members());assertNull(db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team));assertEquals(404,applicant.send("GET","/teams/"+team,null,true,null).statusCode());assertEquals(2,transferNotices(id,"ACCEPTED"));assertEquals(6,db.queryForObject("SELECT accepted_team_version FROM captain_transfers WHERE id=?",Integer.class,id));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='CAPTAIN_CHANGED' AND version=6 AND actor_id=?",Integer.class,team,applicant.user));
    }
    @Test void onlyNamedRecipientCanAcceptAndExplicitConfirmationIsRequired() throws Exception {
        long id=createTransfer();for(var actor:List.of(captain,reviewer,account("ADMIN"),account()))assertEquals(404,actor.send("POST",acceptPath(id),acceptBody(),true,key()).statusCode());var guest=new Client();guest.token();assertEquals(401,guest.send("POST",acceptPath(id),acceptBody(),true,key()).statusCode());assertEquals(403,applicant.send("POST",acceptPath(id),acceptBody(),false,key()).statusCode());assertEquals(400,applicant.send("POST",acceptPath(id),acceptBody(),true,null).statusCode());var body=new HashMap<>(acceptBody());body.put("confirmed",false);assertEquals(400,applicant.send("POST",acceptPath(id),body,true,key()).statusCode());body=new HashMap<>(acceptBody());body.put("actor",captain.user);assertEquals(400,applicant.send("POST",acceptPath(id),body,true,key()).statusCode());assertEquals(400,applicant.send("POST",acceptPath(id)+"?role=ADMIN",acceptBody(),true,key()).statusCode());assertEquals(captain.user,currentCaptain());
    }
    @Test void acceptanceReplayIsStableAfterLaterBlockAndDifferentBodyIsRejected() throws Exception {
        long id=createTransfer();var body=acceptBody();String k=key();var first=data(applicant.send("POST",acceptPath(id),body,true,k));block(applicant,captain.user);assertEquals(first,data(applicant.send("POST",acceptPath(id),body,true,k)));var changed=new HashMap<>(body);changed.put("reason","不同内容");assertCode(applicant.send("POST",acceptPath(id),changed,true,k),409,"IDEMPOTENCY_CONFLICT");assertCode(applicant.send("POST",acceptPath(id),body,true,key()),409,"TRANSFER_CHANGED");assertEquals(6,teamVersion());assertEquals(2,transferNotices(id,"ACCEPTED"));
    }
    @Test void acceptanceRejectsDeadlineVersionBlockAndInactiveOriginalCaptain() throws Exception {
        long id=createTransfer();var stale=new HashMap<>(acceptBody());stale.put("expectedTeamVersion",4);assertCode(applicant.send("POST",acceptPath(id),stale,true,key()),409,"TRANSFER_CONTEXT_CHANGED");block(captain,applicant.user);assertCode(applicant.send("POST",acceptPath(id),acceptBody(),true,key()),409,"INTERACTION_UNAVAILABLE");data(captain.send("DELETE","/me/blocks/"+applicant.user,null,true,null));db.update("UPDATE users SET status='DISABLED' WHERE id=?",captain.user);assertCode(applicant.send("POST",acceptPath(id),acceptBody(),true,key()),409,"INTERACTION_UNAVAILABLE");db.update("UPDATE users SET status='ACTIVE' WHERE id=?",captain.user);when(clock.instant()).thenReturn(NOW.plusSeconds(86400));assertCode(applicant.send("POST",acceptPath(id),acceptBody(),true,key()),409,"TRANSFER_EXPIRED");assertEquals(captain.user,currentCaptain());
    }
    @Test void exitedOrRejoinedRecipientCannotAcceptTheOldHistoricalTransfer() throws Exception {
        long member=joinedMembership();long id=transfer(member,key()).get("id").asLong();leave(member,5,key());long request=submit(applicant,key()).get("id").asLong();approve(request);assertCode(applicant.send("POST",acceptPath(id),acceptBody(),true,key()),409,"TRANSFER_CONTEXT_CHANGED");assertEquals(captain.user,currentCaptain());
    }
    @Test void newCaptainOwnsManagementWhileOldCaptainCanLeaveDespiteHistoricalCaptainRole() throws Exception {
        long id=createTransfer();acceptTransfer(id,key());assertEquals(404,captain.send("GET","/me/teams/"+team,null,true,null).statusCode());assertEquals(200,applicant.send("GET","/me/teams/"+team,null,true,null).statusCode());long old=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,captain.user);long current=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,applicant.user);assertEquals("CAPTAIN",data(captain.send("GET",membershipPath(old),null,true,null)).get("roleSnapshot").asText());assertFalse(data(captain.send("GET",membershipPath(old),null,true,null)).get("currentCaptain").asBoolean());assertCode(applicant.send("POST",membershipPath(current)+"/leave",leaveBody(6),true,key()),409,"CAPTAIN_CANNOT_LEAVE");data(captain.send("POST",membershipPath(old)+"/leave",leaveBody(6),true,key()));assertEquals(1,members());assertEquals(applicant.user,currentCaptain());
    }
    @Test void newCaptainCanRemoveFormerCaptainWithoutOverwritingJoinedRole() throws Exception {
        long id=createTransfer();acceptTransfer(id,key());long old=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,captain.user);data(applicant.send("POST",removePath(old),Map.of("expectedTeamVersion",6,"reason","演示结束"),true,key()));assertEquals("REMOVED",data(captain.send("GET",membershipPath(old),null,true,null)).get("state").asText());assertEquals("CAPTAIN",db.queryForObject("SELECT role_snapshot FROM team_memberships WHERE id=?",String.class,old));assertEquals(1,members());
    }
    @Test void transferBackTargetsFormerCaptainAsCurrentOrdinaryMember() throws Exception {
        long first=createTransfer();acceptTransfer(first,key());long old=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,captain.user);long back=data(applicant.send("POST",transferPath(),Map.of("expectedTeamVersion",6,"targetMembershipId",old,"message","演示转回，主动接收"),true,key())).get("id").asLong();data(captain.send("POST",acceptPath(back),Map.of("expectedVersion",1,"expectedTeamVersion",6,"reason","明确接收转回","confirmed",true),true,key()));assertEquals(captain.user,currentCaptain());assertEquals(7,teamVersion());assertEquals(2,members());
    }
    @Test void newCaptainResubmitsUnchangedPositionsAndOnlyIndependentReviewRestoresPublicRecruitment() throws Exception {
        long id=createTransfer();acceptTransfer(id,key());var draft=data(applicant.send("GET","/me/teams/"+team+"/recruitment-draft",null,true,null));assertEquals("DESIGN",draft.get("captainPositionCode").asText());long submission=data(applicant.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",6,"eligibilityAcknowledged",true),true,key())).get("id").asLong();String review="/admin/team-recruitment-submissions/"+submission;data(reviewer.send("POST",review+"/claim",Map.of("expectedVersion",1),true,key()));var ready=data(reviewer.send("GET",review+"/readiness",null,true,null));assertTrue(ready.get("automaticChecksPassed").asBoolean(),ready.toString());data(reviewer.send("POST",review+"/approve",Map.of("expectedVersion",2,"reason","独立审核演示，非实际核验","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key()));assertEquals(200,applicant.send("GET","/teams/"+team,null,true,null).statusCode());assertEquals(2,members());assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM team_recruitment_submissions WHERE team_id=? AND state='APPROVED'",Integer.class,team));assertEquals("DESIGN",db.queryForObject("SELECT captain_position_code FROM team_recruitment_submissions WHERE id=?",String.class,submission));
    }
    @Test void pendingApplicationsRemainForCurrentCaptainAndOldCaptainLosesAccess() throws Exception {
        var withdrawing=account();skill(withdrawing);
        long member=joinedMembership();var candidate=account();skill(candidate);long request=submit(candidate,key()).get("id").asLong();long withdrawnRequest=submit(withdrawing,key()).get("id").asLong();long transfer=transfer(member,key()).get("id").asLong();acceptTransfer(transfer,key());assertEquals("PENDING",data(applicant.send("GET",captainPath()+"/"+request,null,true,null)).get("application").get("state").asText());assertEquals(404,captain.send("GET",captainPath()+"/"+request,null,true,null).statusCode());data(applicant.send("POST",rejectPath(request),rejectBody(),true,key()));assertEquals("REJECTED",own(candidate,request).get("state").asText()); withdraw(withdrawing,withdrawnRequest,key()); assertEquals(applicant.user,db.queryForObject("SELECT recipient_id FROM notifications WHERE event_key=?",Long.class,"team-application:"+withdrawnRequest+":WITHDRAWN")); assertEquals(captain.user,db.queryForObject("SELECT recipient_id FROM team_requests WHERE id=?",Long.class,withdrawnRequest));
    }
    long pendingRecruitmentForTransfer()throws Exception {
        // Synthetic paused-public fixture; all following submission/review calls are real APIs.
        db.update("UPDATE teams SET approved_submission_id=NULL WHERE id=?",team);
        long submission=data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",5,"eligibilityAcknowledged",true),true,key())).get("id").asLong();data(reviewer.send("POST","/admin/team-recruitment-submissions/"+submission+"/claim",Map.of("expectedVersion",1),true,key()));return submission;
    }
    @Test void acceptedTransferCancelsClaimedPendingRecruitmentAndKeepsItsSnapshot() throws Exception {
        long member=joinedMembership();long submission=pendingRecruitmentForTransfer();long transfer=transfer(member,key()).get("id").asLong();acceptTransfer(transfer,key());assertEquals("CANCELLED",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,submission));assertEquals(applicant.user,db.queryForObject("SELECT closed_by FROM team_recruitment_submissions WHERE id=?",Long.class,submission));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM team_submission_positions WHERE submission_id=?",Integer.class,submission));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND event_key=?",Integer.class,reviewer.user,"transfer-submission-cancelled:"+submission));assertEquals(404,reviewer.send("GET","/admin/team-recruitment-submissions/"+submission+"/readiness",null,true,null).statusCode());
    }
    @Test void acceptanceNotificationFailureRollsBackCaptainPointerEventsAndReceipt() throws Exception {
        long id=createTransfer();Long approved=db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled acceptance notice failure")).doCallRealMethod().when(target).publishCaptainTransfer(applicant.user,scope,revision,id,"ACCEPTED");String k=key();var body=acceptBody();assertEquals(500,applicant.send("POST",acceptPath(id),body,true,k).statusCode());assertEquals(captain.user,currentCaptain());assertEquals(approved,db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team));assertEquals("PENDING",transferRead(applicant,id).get("state").asText());assertEquals(0,transferNotices(id,"ACCEPTED"));assertEquals(5,teamVersion());data(applicant.send("POST",acceptPath(id),body,true,k));assertEquals(applicant.user,currentCaptain());
    }
    @Test void reviewerCancellationNoticeFailureAlsoRollsBackPendingCancellation() throws Exception {
        long member=joinedMembership();long submission=pendingRecruitmentForTransfer();long id=transfer(member,key()).get("id").asLong();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled reviewer cancellation failure")).doCallRealMethod().when(target).publishTransferSubmissionCancellation(reviewer.user,scope,revision,submission);String k=key();var body=acceptBody();assertEquals(500,applicant.send("POST",acceptPath(id),body,true,k).statusCode());assertEquals(captain.user,currentCaptain());assertEquals("PENDING",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,submission));assertEquals(6,teamVersion());data(applicant.send("POST",acceptPath(id),body,true,k));assertEquals("CANCELLED",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,submission));
    }
    @Test void sameKeyConcurrentAcceptanceHasOneCaptainChangeAndStableReceipts() throws Exception {
        long id=createTransfer();String k=key();var body=acceptBody();var r=race(()->applicant.send("POST",acceptPath(id),body,true,k).statusCode(),()->applicant.send("POST",acceptPath(id),body,true,k).statusCode());assertEquals(List.of(200,200),r);assertEquals(6,teamVersion());assertEquals(2,transferNotices(id,"ACCEPTED"));assertEquals(applicant.user,currentCaptain());
    }
    @Test void acceptanceRacingWithdrawalHasOneTerminalWinner() throws Exception {
        long id=createTransfer();var body=acceptBody();var r=race(()->applicant.send("POST",acceptPath(id),body,true,key()).statusCode(),()->captain.send("POST",transferOwn(id)+"/withdraw",transferClose(),true,key()).statusCode());assertEquals(List.of(200,409),r.stream().sorted().toList());String state=transferRead(applicant,id).get("state").asText();assertEquals(state.equals("ACCEPTED")?applicant.user:captain.user,currentCaptain());assertEquals(2,members());
    }
    @Test void acceptanceRacingRecipientExitNeverLeavesACaptainOutsideTeam() throws Exception {
        long member=joinedMembership();long id=transfer(member,key()).get("id").asLong();var body=acceptBody();var r=race(()->applicant.send("POST",acceptPath(id),body,true,key()).statusCode(),()->applicant.send("POST",membershipPath(member)+"/leave",leaveBody(5),true,key()).statusCode());assertEquals(List.of(200,409),r.stream().sorted().toList());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM active_memberships a JOIN teams t ON t.id=a.team_id AND t.captain_id=a.user_id WHERE t.id=?",Integer.class,team));
    }
    @Test void acceptanceRacingRecipientRemovalCannotCreateAnInactiveCaptain() throws Exception {
        long member=joinedMembership();long id=transfer(member,key()).get("id").asLong();var body=acceptBody();var r=race(()->applicant.send("POST",acceptPath(id),body,true,key()).statusCode(),()->captain.send("POST",removePath(member),removeBody(),true,key()).statusCode());assertEquals(1,r.stream().filter(code->code==200).count());assertTrue(r.stream().anyMatch(code->code==404 || code==409));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM active_memberships a JOIN teams t ON t.id=a.team_id AND t.captain_id=a.user_id WHERE t.id=?",Integer.class,team));
    }

    String transferPath(){return "/me/teams/"+team+"/captain-transfers";}
    String transferOwn(long id){return "/me/captain-transfers/"+id;}
    Map<String,Object> transferBody(long member){return Map.of("expectedTeamVersion",teamVersion(),"targetMembershipId",member,"message","请考虑接任队长（合成演示）");}
    JsonNode transfer(long member,String k)throws Exception{return data(captain.send("POST",transferPath(),transferBody(member),true,k));}
    JsonNode transferRead(Client c,long id)throws Exception{return data(c.send("GET",transferOwn(id),null,true,null));}
    Map<String,Object> transferClose(){return Map.of("expectedVersion",1,"reason","本轮演示结束");}
    int transferNotices(long id,String state){return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_key=?",Integer.class,"captain-transfer:"+id+":"+state);}

    @Test void transferIntentBindsBothMemberHistoriesForExactly24HoursWithoutChangingCaptain() throws Exception {
        long member=joinedMembership();long approved=db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team);long id=transfer(member,key()).get("id").asLong();var view=transferRead(applicant,id);assertEquals("PENDING",view.get("state").asText());assertEquals(member,view.get("toMembershipId").asLong());assertEquals(NOW.plusSeconds(86400),Instant.parse(view.get("expiresAt").asText()));assertTrue(view.get("contextValid").asBoolean());assertFalse(view.get("deadlinePassed").asBoolean());assertEquals(2,transferNotices(id,"PENDING"));assertEquals(captain.user,db.queryForObject("SELECT captain_id FROM teams WHERE id=?",Long.class,team));assertEquals(5,teamVersion());assertEquals(2,members());assertEquals(approved,db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team));assertEquals(transferRead(captain,id),view);
    }
    @Test void transferDetailsAndListArePrivateToTheTwoParticipants() throws Exception {
        long id=transfer(joinedMembership(),key()).get("id").asLong();for(var actor:List.of(reviewer,account("ADMIN"),account())){assertEquals(404,actor.send("GET",transferOwn(id),null,true,null).statusCode());assertEquals(0,data(actor.send("GET","/me/captain-transfers",null,true,null)).get("total").asInt());}for(var actor:List.of(captain,applicant))assertEquals(1,data(actor.send("GET","/me/captain-transfers",null,true,null)).get("total").asInt());
    }
    @Test void transferCreationRequiresCurrentCaptainAndCurrentOrdinaryMember() throws Exception {
        long member=joinedMembership();for(var actor:List.of(applicant,reviewer,account("ADMIN")))assertEquals(404,actor.send("POST",transferPath(),transferBody(member),true,key()).statusCode());long own=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,captain.user);assertCode(captain.send("POST",transferPath(),transferBody(own),true,key()),409,"INVALID_TRANSFER_TARGET");leave(member,5,key());assertCode(captain.send("POST",transferPath(),transferBody(member),true,key()),409,"TRANSFER_CONTEXT_CHANGED");
    }
    @Test void transferRequiresSessionCsrfKeyVersionAndStrictInput() throws Exception {
        long member=joinedMembership();var guest=new Client();guest.token();assertEquals(401,guest.send("POST",transferPath(),transferBody(member),true,key()).statusCode());assertEquals(403,captain.send("POST",transferPath(),transferBody(member),false,key()).statusCode());assertEquals(400,captain.send("POST",transferPath(),transferBody(member),true,null).statusCode());var body=new HashMap<>(transferBody(member));body.put("actor",applicant.user);assertEquals(400,captain.send("POST",transferPath(),body,true,key()).statusCode());body=new HashMap<>(transferBody(member));body.put("expectedTeamVersion",4);assertCode(captain.send("POST",transferPath(),body,true,key()),409,"TRANSFER_CONTEXT_CHANGED");body=new HashMap<>(transferBody(member));body.put("message"," ");assertEquals(400,captain.send("POST",transferPath(),body,true,key()).statusCode());assertEquals(400,captain.send("POST",transferPath()+"?role=ADMIN",transferBody(member),true,key()).statusCode());assertEquals(400,captain.send("GET","/me/captain-transfers?size=51",null,true,null).statusCode());
    }
    @Test void transferReplaySurvivesBlockButNewBlockedIntentDoesNotProceed() throws Exception {
        long member=joinedMembership();String k=key();var first=transfer(member,k);block(applicant,captain.user);assertEquals(first,transfer(member,k));var changed=new HashMap<>(transferBody(member));changed.put("message","另一个请求");assertCode(captain.send("POST",transferPath(),changed,true,k),409,"IDEMPOTENCY_CONFLICT");assertCode(captain.send("POST",transferPath(),transferBody(member),true,key()),409,"INTERACTION_UNAVAILABLE");assertEquals(2,transferNotices(first.get("id").asLong(),"PENDING"));
    }
    @Test void transferPendingUniqueSlotRejectsSecondIntentAndDatabaseDuplicate() throws Exception {
        long member=joinedMembership();long id=transfer(member,key()).get("id").asLong();assertCode(captain.send("POST",transferPath(),transferBody(member),true,key()),409,"TRANSFER_PENDING");assertThrows(org.springframework.dao.DuplicateKeyException.class,()->db.update("INSERT INTO captain_transfers(team_id,scope_id,from_user_id,to_user_id,from_membership_id,to_membership_id,team_version,message,created_at,expires_at) SELECT team_id,scope_id,from_user_id,to_user_id,from_membership_id,to_membership_id,team_version,message,created_at,expires_at FROM captain_transfers WHERE id=?",id));
    }
    @Test void senderWithdrawsAndOnlyRecipientRejectsWithStableReceipts() throws Exception {
        long member=joinedMembership();long first=transfer(member,key()).get("id").asLong();assertEquals(404,applicant.send("POST",transferOwn(first)+"/withdraw",transferClose(),true,key()).statusCode());assertEquals(404,captain.send("POST",transferOwn(first)+"/reject",transferClose(),true,key()).statusCode());String k=key();var receipt=data(captain.send("POST",transferOwn(first)+"/withdraw",transferClose(),true,k));assertEquals(receipt,data(captain.send("POST",transferOwn(first)+"/withdraw",transferClose(),true,k)));assertEquals(2,transferNotices(first,"WITHDRAWN"));long second=transfer(member,key()).get("id").asLong();assertEquals("REJECTED",data(applicant.send("POST",transferOwn(second)+"/reject",transferClose(),true,key())).get("state").asText());assertEquals(2,transferNotices(second,"REJECTED"));assertEquals(5,teamVersion());
    }
    @Test void lateTransferReadProjectsDeadlineAndReplacementClosesOldExpiredIntent() throws Exception {
        long member=joinedMembership();long first=transfer(member,key()).get("id").asLong();when(clock.instant()).thenReturn(NOW.plusSeconds(86400));var expired=transferRead(applicant,first);assertTrue(expired.get("deadlinePassed").asBoolean());assertEquals("PENDING",expired.get("state").asText());long next=transfer(member,key()).get("id").asLong();assertNotEquals(first,next);assertEquals("EXPIRED",transferRead(applicant,first).get("state").asText());assertEquals(2,transferNotices(first,"EXPIRED"));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM captain_transfers WHERE team_id=? AND state='PENDING'",Integer.class,team));
    }
    @Test void memberLeavingInvalidatesContextAndNewIntentClosesOldInvalidHistory() throws Exception {
        long member=joinedMembership();var other=account();skill(other);long request=submit(other,key()).get("id").asLong();approve(request);long otherMember=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,other.user);long first=transfer(member,key()).get("id").asLong();leave(member,6,key());assertFalse(transferRead(applicant,first).get("contextValid").asBoolean());transfer(otherMember,key());assertEquals("INVALIDATED",transferRead(applicant,first).get("state").asText());assertEquals(2,transferNotices(first,"INVALIDATED"));
    }
    @Test void blockedOrArchivedExistingTransferCanStillBeRejected() throws Exception {
        long id=transfer(joinedMembership(),key()).get("id").asLong();block(captain,applicant.user);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(90000));assertEquals("REJECTED",data(applicant.send("POST",transferOwn(id)+"/reject",transferClose(),true,key())).get("state").asText());assertEquals(2,members());
    }
    @Test void simultaneousSameKeyTransferCreatesOneIntentAndBothReceipts() throws Exception {
        long member=joinedMembership();String k=key();var body=transferBody(member);var r=race(()->captain.send("POST",transferPath(),body,true,k).statusCode(),()->captain.send("POST",transferPath(),body,true,k).statusCode());assertEquals(List.of(200,200),r);assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM captain_transfers WHERE team_id=?",Integer.class,team));
    }
    @Test void withdrawalRacingRecipientRejectionHasOneTerminalWinner() throws Exception {
        long id=transfer(joinedMembership(),key()).get("id").asLong();var r=race(()->captain.send("POST",transferOwn(id)+"/withdraw",transferClose(),true,key()).statusCode(),()->applicant.send("POST",transferOwn(id)+"/reject",transferClose(),true,key()).statusCode());assertEquals(List.of(200,409),r.stream().sorted().toList());assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM captain_transfer_events WHERE transfer_id=?",Integer.class,id));assertEquals(2,transferNotices(id,"WITHDRAWN")+transferNotices(id,"REJECTED"));
    }
    @Test void transferNotificationFailureRollsBackCreationAndIdempotencyThenRetrySucceeds() throws Exception {
        long member=joinedMembership();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled transfer notice failure")).doCallRealMethod().when(target).publishCaptainTransfer(eq(applicant.user),eq(scope),eq(revision),anyLong(),eq("PENDING"));String k=key();assertEquals(500,captain.send("POST",transferPath(),transferBody(member),true,k).statusCode());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM captain_transfers WHERE team_id=?",Integer.class,team));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='CAPTAIN_TRANSFER_CREATE'",Integer.class,captain.user));transfer(member,k);
    }
    @Test void transferCloseNoticeFailureRollsBackTerminalStateAndCanRetrySameKey() throws Exception {
        long id=transfer(joinedMembership(),key()).get("id").asLong();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled transfer close failure")).doCallRealMethod().when(target).publishCaptainTransfer(applicant.user,scope,revision,id,"WITHDRAWN");String k=key();assertEquals(500,captain.send("POST",transferOwn(id)+"/withdraw",transferClose(),true,k).statusCode());assertEquals("PENDING",transferRead(applicant,id).get("state").asText());assertEquals(0,transferNotices(id,"WITHDRAWN"));data(captain.send("POST",transferOwn(id)+"/withdraw",transferClose(),true,k));
    }

    String removePath(long id){return "/me/teams/"+team+"/memberships/"+id+"/remove";}
    Map<String,Object> removeBody(){return Map.of("expectedTeamVersion",5,"reason","合作安排调整（演示，非官方裁定）");}
    JsonNode remove(long id,String k)throws Exception{return data(captain.send("POST",removePath(id),removeBody(),true,k));}
    int removalNotices(long id){return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_key=?",Integer.class,"team-member-removed:"+id);}

    @Test void removalEndsBoundHistoryReleasesSeatAndNotifiesBothWithoutPublishingReason() throws Exception {
        long id=joinedMembership();assertEquals("REMOVED",remove(id,key()).get("state").asText());assertEquals(1,members());assertEquals(6,teamVersion());assertEquals(2,removalNotices(id));
        var history=data(applicant.send("GET",membershipPath(id),null,true,null));assertEquals("REMOVED",history.get("state").asText());assertEquals(removeBody().get("reason"),history.get("endReason").asText());
        assertEquals(captain.user,db.queryForObject("SELECT removed_by FROM team_memberships WHERE id=?",Long.class,id));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='REMOVED' AND actor_id=? AND version=6",Integer.class,team,captain.user));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_requests WHERE state='ACCEPTED' AND accepted_membership_id=?",Integer.class,id));
        assertEquals(404,applicant.send("GET","/me/teams/"+team+"/members",null,true,null).statusCode());
        assertEquals(404,captain.send("GET",membershipPath(id),null,true,null).statusCode());
        assertFalse(db.queryForObject("SELECT GROUP_CONCAT(body) FROM notifications WHERE event_key=?",String.class,"team-member-removed:"+id).contains((String)removeBody().get("reason")));
    }
    @Test void removalCannotBePerformedByMemberOutsiderOrAdministrativeRole() throws Exception {
        long id=joinedMembership();for(var actor:List.of(applicant,reviewer,account("ADMIN"),account()))assertEquals(404,actor.send("POST",removePath(id),removeBody(),true,key()).statusCode());assertEquals(2,members());
    }
    @Test void removalCannotCrossTeamOrRemoveCaptain() throws Exception {
        long id=joinedMembership();var other=account();long otherTeam=ready(other,NOW.plusSeconds(1800));assertEquals(404,other.send("POST","/me/teams/"+otherTeam+"/memberships/"+id+"/remove",removeBody(),true,key()).statusCode());
        long cap=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,captain.user);assertCode(captain.send("POST",removePath(cap),removeBody(),true,key()),409,"CANNOT_REMOVE_CAPTAIN");assertEquals(2,members());
    }
    @Test void removalRequiresSessionCsrfKeyStrictBodyAndReason() throws Exception {
        long id=joinedMembership();var guest=new Client();guest.token();assertEquals(401,guest.send("POST",removePath(id),removeBody(),true,key()).statusCode());assertEquals(403,captain.send("POST",removePath(id),removeBody(),false,key()).statusCode());assertEquals(400,captain.send("POST",removePath(id),removeBody(),true,null).statusCode());
        for(var body:List.of(Map.of("expectedTeamVersion",5,"reason"," "),Map.of("expectedTeamVersion",0,"reason","演示"),Map.of("expectedTeamVersion",5,"reason","长".repeat(801)),Map.of("expectedTeamVersion",5,"reason","演示","actor",applicant.user)))assertEquals(400,captain.send("POST",removePath(id),body,true,key()).statusCode());
        assertEquals(400,captain.send("POST",removePath(id)+"?role=ADMIN",removeBody(),true,key()).statusCode());assertEquals(2,members());
    }
    @Test void removalReplayIsStableAndChangedBodyOrNewKeyCannotRepeat() throws Exception {
        long id=joinedMembership();String k=key();var first=remove(id,k);assertEquals(first,remove(id,k));assertCode(captain.send("POST",removePath(id),Map.of("expectedTeamVersion",5,"reason","不同原因"),true,k),409,"IDEMPOTENCY_CONFLICT");assertCode(captain.send("POST",removePath(id),removeBody(),true,key()),409,"MEMBERSHIP_CHANGED");assertEquals(2,removalNotices(id));
    }
    @Test void staleTeamVersionAndExitedHistoryCannotBeRemoved() throws Exception {
        long id=joinedMembership();assertCode(captain.send("POST",removePath(id),Map.of("expectedTeamVersion",4,"reason","演示"),true,key()),409,"MEMBERSHIP_CHANGED");leave(id,5,key());assertCode(captain.send("POST",removePath(id),Map.of("expectedTeamVersion",6,"reason","演示"),true,key()),409,"MEMBERSHIP_CHANGED");assertEquals(0,removalNotices(id));
    }
    @Test void blocksArchiveAndDeadlineDoNotPreventEndingExistingMembership() throws Exception {
        long id=joinedMembership();block(applicant,captain.user);block(captain,applicant.user);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(7200));remove(id,key());assertEquals(1,members());assertEquals(2,removalNotices(id));
    }
    @Test void captainCanRemoveDisabledTargetAccount() throws Exception {
        long id=joinedMembership();db.update("UPDATE users SET status='DISABLED' WHERE id=?",applicant.user);remove(id,key());assertEquals(1,members());assertEquals(2,removalNotices(id));
    }
    @Test void removedUserMayReapplyAndOldRemovalKeyDoesNotRemoveNewHistory() throws Exception {
        long id=joinedMembership();String k=key();var first=remove(id,k);long request=submit(applicant,key()).get("id").asLong();approve(request);long next=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,applicant.user);assertNotEquals(id,next);assertEquals(first,remove(id,k));assertEquals(next,db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,applicant.user));assertEquals(2,members());
    }
    @Test void sameKeyConcurrentRemovalCreatesOneEndingAndOneNoticePerRecipient() throws Exception {
        long id=joinedMembership();String k=key();var r=race(()->captain.send("POST",removePath(id),removeBody(),true,k).statusCode(),()->captain.send("POST",removePath(id),removeBody(),true,k).statusCode());assertEquals(List.of(200,200),r);assertEquals(6,teamVersion());assertEquals(2,removalNotices(id));
    }
    @Test void differentKeysConcurrentRemovalHaveOneWinner() throws Exception {
        long id=joinedMembership();var r=race(()->captain.send("POST",removePath(id),removeBody(),true,key()).statusCode(),()->captain.send("POST",removePath(id),removeBody(),true,key()).statusCode());assertEquals(List.of(200,409),r.stream().sorted().toList());assertEquals(1,members());assertEquals(2,removalNotices(id));
    }
    @Test void removalRacingLeaveHasExactlyOneEndAction() throws Exception {
        long id=joinedMembership();var r=race(()->captain.send("POST",removePath(id),removeBody(),true,key()).statusCode(),()->applicant.send("POST",membershipPath(id)+"/leave",leaveBody(5),true,key()).statusCode());assertEquals(List.of(200,409),r.stream().sorted().toList());assertEquals(1,members());assertEquals(6,teamVersion());assertEquals(2,removalNotices(id)+exitNotices(id));
    }
    @Test void removalRacingApprovalPreservesCountsAndTeamVersion() throws Exception {
        var other=account();skill(other);long request=submit(other,key()).get("id").asLong();long id=joinedMembership();var r=race(()->captain.send("POST",removePath(id),removeBody(),true,key()).statusCode(),()->captain.send("POST",approvePath(request),approveBody(),true,key()).statusCode());assertEquals(200,r.get(1));assertTrue(r.get(0)==200 || r.get(0)==409);assertEquals(r.get(0)==200?2:3,members());assertEquals(r.get(0)==200?7:6,teamVersion());
    }
    @Test void removalNotificationFailureRollsBackHistorySeatEventAndReceiptThenRetryWorks() throws Exception {
        long id=joinedMembership();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled removal notice failure")).doCallRealMethod().when(target).publishMemberRemoval(captain.user,scope,revision,team,id,true);String k=key();assertEquals(500,captain.send("POST",removePath(id),removeBody(),true,k).statusCode());assertEquals(2,members());assertEquals(5,teamVersion());assertEquals(0,removalNotices(id));assertNull(db.queryForObject("SELECT removed_by FROM team_memberships WHERE id=?",Long.class,id));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_MEMBER_REMOVE'",Integer.class,captain.user));remove(id,k);assertEquals(2,removalNotices(id));
    }
    @Test void databaseRejectsRemovalWithoutRemoverAndSelfRemovalHistory() throws Exception {
        long id=joinedMembership();for(String sql:List.of("UPDATE team_memberships SET left_at=joined_at,end_reason='演示',end_action='REMOVED' WHERE id=?","UPDATE team_memberships SET left_at=joined_at,end_reason='演示',end_action='REMOVED',removed_by=user_id WHERE id=?")){var e=assertThrows(org.springframework.dao.DataAccessException.class,()->db.update(sql,id));var cause=assertInstanceOf(SQLException.class,e.getMostSpecificCause());assertEquals(3819,cause.getErrorCode());assertTrue(cause.getMessage().contains("ck_membership_remover"));}assertEquals(2,members());
    }

    long joinedMembership() throws Exception {
        long request=submit(applicant,key()).get("id").asLong();approve(request);
        return db.queryForObject("SELECT accepted_membership_id FROM team_requests WHERE id=?",Long.class,request);
    }
    String membershipPath(long id){return "/me/team-memberships/"+id;}
    Map<String,Object> leaveBody(long version){return Map.of("expectedTeamVersion",version,"reasonCode","SCHEDULE_CHANGED");}
    JsonNode leave(long id,long version,String k)throws Exception{return data(applicant.send("POST",membershipPath(id)+"/leave",leaveBody(version),true,k));}
    long teamVersion(){return db.queryForObject("SELECT version FROM teams WHERE id=?",Long.class,team);}
    int exitNotices(long id){return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_key=?",Integer.class,"team-member-exit:"+id);}

    @Test void ownMembershipListIncludesCaptainAndJoinedMemberButNeverOtherUsers() throws Exception {
        long id=joinedMembership();var mine=data(applicant.send("GET","/me/team-memberships",null,true,null));
        assertEquals(1,mine.get("total").asInt());var item=mine.get("items").get(0);
        assertEquals(Long.toString(id),item.get("membershipId").asText());assertEquals("ACTIVE",item.get("state").asText());assertEquals("MEMBER",item.get("roleSnapshot").asText());assertTrue(item.get("positionId").isString());assertFalse(item.get("currentCaptain").asBoolean());
        var cap=data(captain.send("GET","/me/team-memberships",null,true,null)).get("items").get(0);assertTrue(cap.get("currentCaptain").asBoolean());assertEquals("CAPTAIN",cap.get("roleSnapshot").asText());
        assertEquals(0,data(reviewer.send("GET","/me/team-memberships",null,true,null)).get("total").asInt());
        for(var actor:List.of(captain,reviewer,account("ADMIN"),account()))assertEquals(404,actor.send("GET",membershipPath(id),null,true,null).statusCode());
    }
    @Test void activeMembersSeeMinimalRosterWithCaptainCountAndPagination() throws Exception {
        joinedMembership();var roster=data(applicant.send("GET","/me/teams/"+team+"/members?size=1",null,true,null));
        assertEquals(2,roster.get("total").asInt());assertEquals(5,roster.get("teamVersion").asInt());assertEquals(1,roster.get("items").size());
        assertFalse(roster.get("canManageMembers").asBoolean());
        assertTrue(data(captain.send("GET","/me/teams/"+team+"/members?page=2&size=1",null,true,null)).get("canManageMembers").asBoolean());
        var cap=roster.get("items").get(0);assertEquals(Long.toString(captain.user),cap.get("userId").asText());assertEquals("CAPTAIN",cap.get("role").asText());
        var fields=new HashSet<String>();cap.properties().forEach(e->fields.add(e.getKey()));assertEquals(Set.of("membershipId","userId","nickname","role","positionId","joinedAt"),fields);
        var second=data(captain.send("GET","/me/teams/"+team+"/members?page=2&size=1",null,true,null)).get("items").get(0);assertEquals("MEMBER",second.get("role").asText());assertTrue(second.get("positionId").isString());
        assertEquals(0,data(applicant.send("GET","/me/teams/"+team+"/members?page=3&size=1",null,true,null)).get("items").size());
        var spec=applicant.http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,spec.statusCode());
        var schemas=json.readTree(spec.body()).get("components").get("schemas");
        for(String name:List.of("TeamMembershipLeave","TeamMembershipReceipt","TeamMembershipOwnItem","TeamMembershipOwnPage","TeamMembershipMember","TeamMembershipRoster"))assertNotNull(schemas.get(name),name);
        assertNotNull(schemas.get("TeamMembershipReceipt").get("properties").get("membershipId"));assertNotNull(schemas.get("TeamMembershipRoster").get("properties").get("teamVersion"));
    }
    @Test void pendingApplicantsOutsidersAndAdministratorsCannotReadRoster() throws Exception {
        submit(applicant,key());for(var actor:List.of(applicant,reviewer,account("ADMIN"),account()))assertEquals(404,actor.send("GET","/me/teams/"+team+"/members",null,true,null).statusCode());
        var guest=new Client();assertEquals(401,guest.send("GET","/me/teams/"+team+"/members",null,false,null).statusCode());assertEquals(401,guest.send("GET","/me/team-memberships",null,false,null).statusCode());
    }
    @Test void memberExitReleasesOnlyOwnSeatAndPreservesAcceptedApplicationHistory() throws Exception {
        long id=joinedMembership();when(clock.instant()).thenReturn(NOW.plusSeconds(30));var receipt=leave(id,5,key());assertEquals("EXITED",receipt.get("state").asText());assertEquals(6,receipt.get("teamVersion").asInt());assertEquals(1,members());assertEquals(2,exitNotices(id));
        var history=data(applicant.send("GET",membershipPath(id),null,true,null));assertEquals("EXITED",history.get("state").asText());assertEquals("SCHEDULE_CHANGED: 可投入时间变化",history.get("endReason").asText());assertEquals(NOW.plusSeconds(30),Instant.parse(history.get("leftAt").asText()));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_requests WHERE accepted_membership_id=? AND state='ACCEPTED'",Integer.class,id));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM team_memberships WHERE team_id=?",Integer.class,team));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='EXITED' AND actor_id=? AND version=6",Integer.class,team,applicant.user));
        assertEquals(1,data(captain.send("GET","/me/teams/"+team+"/members",null,true,null)).get("total").asInt());assertEquals(404,applicant.send("GET","/me/teams/"+team+"/members",null,true,null).statusCode());
        String notices=db.queryForObject("SELECT GROUP_CONCAT(body) FROM notifications WHERE event_key=?",String.class,"team-member-exit:"+id);assertFalse(notices.contains("SCHEDULE_CHANGED"));assertFalse(notices.contains("可投入时间"));
    }
    @Test void exitReplayIsStableAndDifferentBodyOrNewKeyCannotExitTwice() throws Exception {
        long id=joinedMembership();String k=key();var first=leave(id,5,k);assertEquals(first,leave(id,5,k));
        assertCode(applicant.send("POST",membershipPath(id)+"/leave",Map.of("expectedTeamVersion",5,"reasonCode","OTHER"),true,k),409,"IDEMPOTENCY_CONFLICT");
        assertCode(applicant.send("POST",membershipPath(id)+"/leave",leaveBody(6),true,key()),409,"MEMBERSHIP_CHANGED");assertEquals(2,exitNotices(id));assertEquals(6,teamVersion());
    }
    @Test void leaveNeverAllowsCaptainOrAdminToActAsAnotherMember() throws Exception {
        long id=joinedMembership();for(var actor:List.of(captain,reviewer,account("ADMIN"),account()))assertEquals(404,actor.send("POST",membershipPath(id)+"/leave",leaveBody(5),true,key()).statusCode());assertEquals(2,members());
    }
    @Test void captainCannotLeaveButCanExplicitlyDissolveMultiMemberTeam() throws Exception {
        joinedMembership();long id=db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,captain.user);
        assertCode(captain.send("POST",membershipPath(id)+"/leave",leaveBody(5),true,key()),409,"CAPTAIN_CANNOT_LEAVE");data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",5,"reason","测试"),true,key()));assertEquals(0,members());assertEquals("ENDED",data(captain.send("GET",membershipPath(id),null,false,null)).get("state").asText());
    }
    @Test void exitRequiresSessionCsrfKeyKnownFieldsReasonAndPositiveVersion() throws Exception {
        long id=joinedMembership();String path=membershipPath(id)+"/leave";var guest=new Client();guest.token();assertEquals(401,guest.send("POST",path,leaveBody(5),true,key()).statusCode());assertEquals(403,applicant.send("POST",path,leaveBody(5),false,key()).statusCode());
        for(String k:new String[]{null,"short","a".repeat(101)})assertEquals(400,applicant.send("POST",path,leaveBody(5),true,k).statusCode());
        for(Object body:List.of(Map.of("expectedTeamVersion",0,"reasonCode","OTHER"),Map.of("expectedTeamVersion",5,"reasonCode","UNKNOWN"),Map.of("expectedTeamVersion",5),Map.of("expectedTeamVersion",5,"reasonCode","OTHER","actor",captain.user),Map.of("expectedTeamVersion",5,"reasonCode",0)))assertEquals(400,applicant.send("POST",path,body,true,key()).statusCode());
        assertEquals(400,applicant.send("POST",path+"?role=ADMIN",leaveBody(5),true,key()).statusCode());assertEquals(2,members());
    }
    @Test void membershipReadsRejectInvalidIdsFiltersAndDuplicatePagination() throws Exception {
        joinedMembership();for(String path:List.of("/me/team-memberships?userId="+captain.user,"/me/team-memberships?size=51","/me/team-memberships?page=0","/me/team-memberships?page=1&page=2","/me/team-memberships/0","/me/team-memberships/9223372036854775808","/me/teams/"+team+"/members?email=true","/me/teams/"+team+"/members?size=0"))assertEquals(400,applicant.send("GET",path,null,true,null).statusCode());
    }
    @Test void staleTeamVersionCannotSilentlyExit() throws Exception {
        long id=joinedMembership();assertCode(applicant.send("POST",membershipPath(id)+"/leave",leaveBody(4),true,key()),409,"MEMBERSHIP_CHANGED");assertEquals(2,members());assertEquals(0,exitNotices(id));
    }
    @Test void blocksArchiveAndDeadlineDoNotTrapExistingMember() throws Exception {
        long id=joinedMembership();block(captain,applicant.user);block(applicant,captain.user);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(7200));
        assertEquals(2,data(applicant.send("GET","/me/teams/"+team+"/members",null,true,null)).get("total").asInt());leave(id,5,key());assertEquals(1,members());assertEquals(2,exitNotices(id));
    }
    @Test void leavingAllowsNewTeamAndDoesNotRestorePreviouslyInvalidatedRequests() throws Exception {
        var other=account();long secondTeam=ready(other,NOW.plusSeconds(1800));long pending=data(applicant.send("POST","/teams/"+secondTeam+"/applications",body(),true,key())).get("id").asLong();long id=joinedMembership();assertEquals("INVALIDATED",own(applicant,pending).get("state").asText());leave(id,5,key());
        assertEquals("INVALIDATED",own(applicant,pending).get("state").asText());long fresh=data(applicant.send("POST","/teams/"+secondTeam+"/applications",body(),true,key())).get("id").asLong();assertNotEquals(pending,fresh);
        data(other.send("POST","/me/teams/"+secondTeam+"/applications/"+fresh+"/approve",approveBody(),true,key()));assertEquals(secondTeam,db.queryForObject("SELECT team_id FROM active_memberships WHERE scope_id=? AND user_id=?",Long.class,scope,applicant.user));
    }
    @Test void rejoinCreatesNewHistoryAndOldExitKeyCannotRemoveIt() throws Exception {
        long id=joinedMembership();String k=key();var receipt=leave(id,5,k);long nextRequest=submit(applicant,key()).get("id").asLong();approve(nextRequest);long nextId=db.queryForObject("SELECT accepted_membership_id FROM team_requests WHERE id=?",Long.class,nextRequest);assertNotEquals(id,nextId);
        assertEquals(receipt,leave(id,5,k));assertEquals(2,members());assertEquals(nextId,db.queryForObject("SELECT membership_id FROM active_memberships WHERE team_id=? AND user_id=?",Long.class,team,applicant.user));assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM team_memberships WHERE team_id=?",Integer.class,team));assertEquals("ACTIVE",data(applicant.send("GET",membershipPath(nextId),null,true,null)).get("state").asText());
    }
    @Test void concurrentSameKeyExitHasOneEventAndBothReceipts() throws Exception {
        long id=joinedMembership();String k=key();var results=race(()->applicant.send("POST",membershipPath(id)+"/leave",leaveBody(5),true,k).statusCode(),()->applicant.send("POST",membershipPath(id)+"/leave",leaveBody(5),true,k).statusCode());assertEquals(List.of(200,200),results);assertEquals(1,members());assertEquals(2,exitNotices(id));assertEquals(6,teamVersion());
    }
    @Test void concurrentDifferentKeysExitHasOneWinner() throws Exception {
        long id=joinedMembership();var results=race(()->applicant.send("POST",membershipPath(id)+"/leave",leaveBody(5),true,key()).statusCode(),()->applicant.send("POST",membershipPath(id)+"/leave",leaveBody(5),true,key()).statusCode());assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(2,exitNotices(id));assertEquals(6,teamVersion());
    }
    @Test void exitRacingApprovalPreservesVersionAndMemberCount() throws Exception {
        var other=account();skill(other);long second=submit(other,key()).get("id").asLong();long id=joinedMembership();
        var results=race(()->applicant.send("POST",membershipPath(id)+"/leave",leaveBody(5),true,key()).statusCode(),()->captain.send("POST",approvePath(second),approveBody(),true,key()).statusCode());assertEquals(200,results.get(1));assertTrue(results.get(0)==200 || results.get(0)==409);assertEquals(results.get(0)==200?2:3,members());assertEquals(results.get(0)==200?7:6,teamVersion());assertEquals(members(),db.queryForObject("SELECT COUNT(*) FROM team_memberships WHERE team_id=? AND left_at IS NULL",Integer.class,team));
    }
    @Test void captainNoticeFailureRollsBackExitIncludingFirstNoticeAndRetryWorks() throws Exception {
        long id=joinedMembership();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled exit notice failure")).doCallRealMethod().when(target).publishMemberExit(captain.user,scope,revision,team,id,true);
        String k=key();assertEquals(500,applicant.send("POST",membershipPath(id)+"/leave",leaveBody(5),true,k).statusCode());assertEquals(2,members());assertEquals(5,teamVersion());assertEquals(0,exitNotices(id));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_MEMBER_LEAVE'",Integer.class,applicant.user));assertEquals("ACTIVE",data(applicant.send("GET",membershipPath(id),null,true,null)).get("state").asText());leave(id,5,k);assertEquals(2,exitNotices(id));
    }
    @Test void captainCanDissolveAfterOtherMembersExitAndEndedHistoryRemainsReadable() throws Exception {
        long id=joinedMembership();leave(id,5,key());data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",6,"reason","演示结束"),true,key()));assertEquals(0,members());
        var cap=data(captain.send("GET","/me/team-memberships",null,true,null)).get("items").get(0);assertEquals("ENDED",cap.get("state").asText());assertEquals("DISSOLVED",cap.get("lifecycle").asText());assertEquals("EXITED",data(applicant.send("GET",membershipPath(id),null,true,null)).get("state").asText());assertEquals(404,captain.send("GET","/me/teams/"+team+"/members",null,true,null).statusCode());
    }
    @Test void databaseRejectsInconsistentExitStateWithoutEndingMembership() throws Exception {
        long id=joinedMembership();
        for(String sql:List.of("UPDATE team_memberships SET end_action='EXITED' WHERE id=?","UPDATE team_memberships SET left_at=joined_at,end_reason='测试' WHERE id=?")) {
            var error=assertThrows(org.springframework.dao.DataAccessException.class,()->db.update(sql,id));
            var cause=assertInstanceOf(SQLException.class,error.getMostSpecificCause());assertEquals(3819,cause.getErrorCode());assertTrue(cause.getMessage().contains("ck_membership_end_action"));
        }
        assertEquals(2,members());
    }

    String captainPath(){return "/me/teams/"+team+"/applications";}
    String rejectPath(long id){return captainPath()+"/"+id+"/reject";}
    String approvePath(long id){return captainPath()+"/"+id+"/approve";}
    Map<String,Object> approveBody(){return Map.of("expectedVersion",1,"reason","已核对当前岗位及资格原文（演示）","eligibilityAcknowledged",true);}
    JsonNode approve(long id)throws Exception{return data(captain.send("POST",approvePath(id),approveBody(),true,key()));}
    @Test void approvalCreatesBoundMemberHistoryActiveRelationAndBothNotices() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();assertEquals("ACCEPTED",approve(id).get("state").asText());assertEquals(2,members());assertEquals(0,pending());assertEquals(2,events(id));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_requests r JOIN active_memberships a ON a.membership_id=r.accepted_membership_id AND a.user_id=r.applicant_id AND a.scope_id=r.scope_id AND a.team_id=r.team_id JOIN team_memberships m ON m.id=a.membership_id AND m.position_id=r.position_id WHERE r.id=? AND m.role_snapshot='MEMBER'",Integer.class,id));
        assertEquals(2,notices(id,"ACCEPTED"));assertEquals(5,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,team));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_events WHERE team_id=? AND action='JOINED'",Integer.class,team));
    }
    @Test void approvalReplaySurvivesLaterBlockAndDoesNotDuplicateMembership() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();String k=key();var first=data(captain.send("POST",approvePath(id),approveBody(),true,k));block(applicant,captain.user);
        assertEquals(first,data(captain.send("POST",approvePath(id),approveBody(),true,k)));assertEquals(2,members());assertEquals(2,events(id));assertEquals(2,notices(id,"ACCEPTED"));
        assertCode(captain.send("POST",approvePath(id),Map.of("expectedVersion",1,"reason","其他内容","eligibilityAcknowledged",true),true,k),409,"IDEMPOTENCY_CONFLICT");
        assertCode(captain.send("POST",approvePath(id),approveBody(),true,key()),409,"APPLICATION_CHANGED");
    }
    @Test void approvalRejectsApplicantAdminAndCrossTeamPrivileges() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();for(var actor:List.of(applicant,reviewer,account("ADMIN"),account()))assertEquals(404,actor.send("POST",approvePath(id),approveBody(),true,key()).statusCode());
        var other=account();long second=ready(other,NOW.plusSeconds(1800));assertEquals(404,other.send("POST","/me/teams/"+second+"/applications/"+id+"/approve",approveBody(),true,key()).statusCode());assertEquals(1,members());
    }
    @Test void approvalRequiresSessionCsrfKeyVersionAndExplicitQualificationAcknowledgement() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();var guest=new Client();guest.token();assertEquals(401,guest.send("POST",approvePath(id),approveBody(),true,key()).statusCode());assertEquals(403,captain.send("POST",approvePath(id),approveBody(),false,key()).statusCode());assertEquals(400,captain.send("POST",approvePath(id),approveBody(),true,null).statusCode());
        var b=new HashMap<>(approveBody());b.put("eligibilityAcknowledged",false);assertEquals(400,captain.send("POST",approvePath(id),b,true,key()).statusCode());b=new HashMap<>(approveBody());b.put("actor",applicant.user);assertEquals(400,captain.send("POST",approvePath(id),b,true,key()).statusCode());
        b=new HashMap<>(approveBody());b.put("expectedVersion",2);assertCode(captain.send("POST",approvePath(id),b,true,key()),409,"APPLICATION_CHANGED");assertEquals(400,captain.send("POST",approvePath(id)+"?role=ADMIN",approveBody(),true,key()).statusCode());
    }
    @Test void approvalRechecksBothBlockDirections() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();for(var owner:List.of(applicant,captain)){long target=owner==applicant?captain.user:applicant.user;block(owner,target);assertCode(captain.send("POST",approvePath(id),approveBody(),true,key()),409,"INTERACTION_UNAVAILABLE");data(owner.send("DELETE","/me/blocks/"+target,null,true,null));}assertEquals(1,members());
    }
    @Test void approvalRechecksSourceVisibilityAndOfficialRevision() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);assertCode(captain.send("POST",approvePath(id),approveBody(),true,key()),409,"RECRUITMENT_UNAVAILABLE");assertEquals(1,members());
    }
    @Test void approvalRechecksSkillsAndDisabledTags() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();db.update("DELETE FROM user_skills WHERE user_id=?",applicant.user);assertCode(captain.send("POST",approvePath(id),approveBody(),true,key()),409,"SKILL_REQUIREMENTS_NOT_MET");assertEquals(1,members());
    }
    @Test void approvalRechecksDeadlineAndTerminalState() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();when(clock.instant()).thenReturn(NOW.plusSeconds(1800));assertCode(captain.send("POST",approvePath(id),approveBody(),true,key()),409,"APPLICATION_EXPIRED");when(clock.instant()).thenReturn(NOW);withdraw(applicant,id,key());assertCode(captain.send("POST",approvePath(id),approveBody(),true,key()),409,"APPLICATION_CHANGED");
    }
    @Test void approvalRejectsDissolvedTeamAndInactiveApplicant() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();db.update("UPDATE users SET status='DISABLED' WHERE id=?",applicant.user);assertCode(captain.send("POST",approvePath(id),approveBody(),true,key()),409,"INTERACTION_UNAVAILABLE");db.update("UPDATE users SET status='ACTIVE' WHERE id=?",applicant.user);
        data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",4,"reason","演示结束"),true,key()));assertCode(captain.send("POST",approvePath(id),approveBody(),true,key()),409,"APPLICATION_CHANGED");
    }
    @Test void concurrentApprovalsForLastSeatAllowExactlyOneMember() throws Exception {
        // Synthetic two-person approved snapshot; only test setup changes it, never a production update path.
        db.update("UPDATE team_recruitment_submissions SET capacity=2 WHERE team_id=?",team);db.update("UPDATE team_submission_positions SET target_count=1 WHERE team_id=? AND code='DESIGN'",team);
        var other=account();skill(other);long first=submit(applicant,key()).get("id").asLong(),second=submit(other,key()).get("id").asLong();
        var results=race(()->captain.send("POST",approvePath(first),approveBody(),true,key()).statusCode(),()->captain.send("POST",approvePath(second),approveBody(),true,key()).statusCode());
        assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(2,members());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_requests WHERE team_id=? AND state='ACCEPTED'",Integer.class,team));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM team_memberships WHERE team_id=?",Integer.class,team)); // exactly captain + one member
    }
    @Test void sameKeyConcurrentApprovalHasOneMemberHistoryAndReceipt() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();String k=key();var results=race(()->captain.send("POST",approvePath(id),approveBody(),true,k).statusCode(),()->captain.send("POST",approvePath(id),approveBody(),true,k).statusCode());assertEquals(List.of(200,200),results);assertEquals(2,members());assertEquals(2,events(id));assertEquals(2,notices(id,"ACCEPTED"));
    }
    @Test void concurrentSameScopeTeamsCannotBothAcceptOneApplicant() throws Exception {
        var other=account();long secondTeam=ready(other,NOW.plusSeconds(1800));long first=submit(applicant,key()).get("id").asLong();long second=data(applicant.send("POST","/teams/"+secondTeam+"/applications",body(),true,key())).get("id").asLong();
        var results=race(()->captain.send("POST",approvePath(first),approveBody(),true,key()).statusCode(),()->other.send("POST","/me/teams/"+secondTeam+"/applications/"+second+"/approve",approveBody(),true,key()).statusCode());assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE scope_id=? AND user_id=?",Integer.class,scope,applicant.user));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_requests WHERE scope_id=? AND state='INVALIDATED'",Integer.class,scope));assertEquals(0,pending());
    }
    @Test void approvalRacingWithdrawalHasOneTerminalWinner() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();var results=race(()->captain.send("POST",approvePath(id),approveBody(),true,key()).statusCode(),()->applicant.send("POST","/me/team-applications/"+id+"/withdraw",withdrawBody(),true,key()).statusCode());assertEquals(List.of(200,409),results.stream().sorted().toList());String state=own(applicant,id).get("state").asText();assertEquals(state.equals("ACCEPTED")?2:1,members());assertEquals(2,events(id));
    }
    @Test void acceptanceNotificationFailureRollsBackMembershipRequestTeamAndReceipt() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled join notification failure")).doCallRealMethod().when(target).publishApplicationOutcome(applicant.user,scope,revision,team,id,"ACCEPTED",false);
        String k=key();assertEquals(500,captain.send("POST",approvePath(id),approveBody(),true,k).statusCode());assertEquals(1,members());assertEquals(1,events(id));assertEquals(1,pending());assertEquals(4,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,team));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_APPLICATION_APPROVE'",Integer.class,captain.user));data(captain.send("POST",approvePath(id),approveBody(),true,k));
    }
    @Test void invalidationNotificationFailureAlsoRollsBackSelectedJoin() throws Exception {
        var other=account();long secondTeam=ready(other,NOW.plusSeconds(1800));long id=submit(applicant,key()).get("id").asLong();long second=data(applicant.send("POST","/teams/"+secondTeam+"/applications",body(),true,key())).get("id").asLong();
        NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled invalidation failure")).doCallRealMethod().when(target).publishApplicationOutcome(applicant.user,scope,revision,secondTeam,second,"INVALIDATED",false);
        String k=key();assertEquals(500,captain.send("POST",approvePath(id),approveBody(),true,k).statusCode());assertEquals(1,members());assertEquals(2,pending());assertEquals("PENDING",own(applicant,second).get("state").asText());data(captain.send("POST",approvePath(id),approveBody(),true,k));assertEquals("INVALIDATED",own(applicant,second).get("state").asText());
    }
    Map<String,Object> rejectBody(){return Map.of("expectedVersion",1,"reason","本次岗位安排不适合（演示）");}
    @Test void rejectionClosesIntentWithReasonAndNotifiesApplicantWithoutJoining() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();var result=data(captain.send("POST",rejectPath(id),rejectBody(),true,key()));
        assertEquals("REJECTED",result.get("state").asText());assertEquals(2,result.get("version").asInt());assertEquals(0,pending());assertEquals(1,members());assertEquals(2,events(id));
        assertEquals(rejectBody().get("reason"),own(applicant,id).get("closeReason").asText());
        assertEquals(1,notices(id,"REJECTED"));assertEquals(applicant.user,db.queryForObject("SELECT recipient_id FROM notifications WHERE event_key=?",Long.class,"team-application:"+id+":REJECTED"));
        assertEquals("/account/team-applications/"+id,db.queryForObject("SELECT target_path FROM notifications WHERE event_key=?",String.class,"team-application:"+id+":REJECTED"));
        assertEquals(4,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,team));assertNotEquals(id,submit(applicant,key()).get("id").asLong());
    }
    @Test void rejectionReplayIsStableAndChangedPayloadOrTerminalNewKeyConflict() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();String k=key();var first=data(captain.send("POST",rejectPath(id),rejectBody(),true,k));
        assertEquals(first,data(captain.send("POST",rejectPath(id),rejectBody(),true,k)));assertEquals(2,events(id));assertEquals(1,notices(id,"REJECTED"));
        assertCode(captain.send("POST",rejectPath(id),Map.of("expectedVersion",1,"reason","其他原因"),true,k),409,"IDEMPOTENCY_CONFLICT");
        assertCode(captain.send("POST",rejectPath(id),rejectBody(),true,key()),409,"APPLICATION_CHANGED");
    }
    @Test void rejectionDoesNotAllowAdministrativeOrApplicantBypass() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();for(var actor:List.of(applicant,reviewer,account("ADMIN"),account()))assertEquals(404,actor.send("POST",rejectPath(id),rejectBody(),true,key()).statusCode());
        var guest=new Client();guest.token();assertEquals(401,guest.send("POST",rejectPath(id),rejectBody(),true,key()).statusCode());assertEquals("PENDING",own(applicant,id).get("state").asText());
    }
    @Test void rejectionRejectsCrossTeamRequestIds() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();var other=account();long second=ready(other,NOW.plusSeconds(1800));
        assertEquals(404,other.send("POST","/me/teams/"+second+"/applications/"+id+"/reject",rejectBody(),true,key()).statusCode());assertEquals(1,pending());
    }
    @Test void rejectionRequiresCsrfKeyAndValidVersionAndReason() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();assertEquals(403,captain.send("POST",rejectPath(id),rejectBody(),false,key()).statusCode());assertEquals(400,captain.send("POST",rejectPath(id),rejectBody(),true,null).statusCode());
        for(var body:List.of(Map.of("expectedVersion",1,"reason"," "),Map.of("expectedVersion",1,"reason","长".repeat(801)),Map.of("expectedVersion",0,"reason","测试"),Map.of("expectedVersion",1,"reason","测试","actor",applicant.user)))assertEquals(400,captain.send("POST",rejectPath(id),body,true,key()).statusCode());
        assertEquals(400,captain.send("POST",rejectPath(id)+"?role=ADMIN",rejectBody(),true,key()).statusCode());
        assertCode(captain.send("POST",rejectPath(id),Map.of("expectedVersion",2,"reason","测试"),true,key()),409,"APPLICATION_CHANGED");assertEquals(1,events(id));
    }
    @Test void expiredIntentCannotBeStampedRejected() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();when(clock.instant()).thenReturn(NOW.plusSeconds(1800));assertCode(captain.send("POST",rejectPath(id),rejectBody(),true,key()),409,"APPLICATION_EXPIRED");assertEquals("PENDING",own(applicant,id).get("state").asText());
    }
    @Test void dissolvedTeamCannotRejectOrWithdrawItsAlreadyInvalidatedRequest() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",4,"reason","演示解散"),true,key()));
        assertCode(captain.send("POST",rejectPath(id),rejectBody(),true,key()),409,"APPLICATION_CHANGED");assertCode(applicant.send("POST","/me/team-applications/"+id+"/withdraw",withdrawBody(),true,key()),409,"APPLICATION_CHANGED");assertEquals("INVALIDATED",own(applicant,id).get("state").asText());assertEquals(0,pending());
    }
    @Test void blockAndSourceArchiveDoNotPreventNegativeClosureOfExistingIntent() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();block(applicant,captain.user);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertEquals("REJECTED",data(captain.send("POST",rejectPath(id),rejectBody(),true,key())).get("state").asText());
    }
    @Test void withdrawnAndRejectedStatesCannotBeReprocessed() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();withdraw(applicant,id,key());assertCode(captain.send("POST",rejectPath(id),rejectBody(),true,key()),409,"APPLICATION_CHANGED");
        id=submit(applicant,key()).get("id").asLong();data(captain.send("POST",rejectPath(id),rejectBody(),true,key()));assertCode(applicant.send("POST","/me/team-applications/"+id+"/withdraw",withdrawBody(),true,key()),409,"APPLICATION_CHANGED");
    }
    @Test void concurrentRejectionSameKeyReturnsOneReceiptAndNotice() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();String k=key();var results=race(()->captain.send("POST",rejectPath(id),rejectBody(),true,k).statusCode(),()->captain.send("POST",rejectPath(id),rejectBody(),true,k).statusCode());assertEquals(List.of(200,200),results);assertEquals(2,events(id));assertEquals(1,notices(id,"REJECTED"));
    }
    @Test void rejectionRacingWithdrawalHasOneTerminalWinner() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();var results=race(()->captain.send("POST",rejectPath(id),rejectBody(),true,key()).statusCode(),()->applicant.send("POST","/me/team-applications/"+id+"/withdraw",withdrawBody(),true,key()).statusCode());assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(2,events(id));assertEquals(0,pending());assertEquals(1,members());assertEquals(1,notices(id,"REJECTED")+notices(id,"WITHDRAWN"));
    }
    @Test void rejectionNotificationFailureRollsBackAllWritesAndCanRetry() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled rejection failure")).doCallRealMethod().when(target).publishApplicationRejection(applicant.user,scope,revision,id);
        String k=key();assertEquals(500,captain.send("POST",rejectPath(id),rejectBody(),true,k).statusCode());assertEquals("PENDING",own(applicant,id).get("state").asText());assertEquals(1,pending());assertEquals(1,events(id));assertEquals(0,notices(id,"REJECTED"));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_APPLICATION_REJECT'",Integer.class,captain.user));data(captain.send("POST",rejectPath(id),rejectBody(),true,k));
    }
    @Test void captainReadsMinimalSummaryAndSeparateSubmittedText() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();
        var page=data(captain.send("GET",captainPath(),null,false,null));assertEquals(1,page.get("total").asInt());
        var summary=page.get("items").get(0);var names=new HashSet<String>();summary.propertyNames().forEach(names::add);
        assertEquals(Set.of("id","teamId","recruitmentVersion","positionCode","positionTitle","state","version","createdAt","expiresAt","deadlinePassed","closedAt"),names);
        assertEquals("DESIGN",summary.get("positionCode").asText());assertFalse(summary.has("message"));
        var detail=data(captain.send("GET",captainPath()+"/"+id,null,false,null));
        names.clear();detail.propertyNames().forEach(names::add);assertEquals(Set.of("application","message","closeReason","recruitmentCurrent"),names);
        assertEquals(body().get("message"),detail.get("message").asText());assertEquals(summary,detail.get("application"));
    }
    @Test void captainObjectReadsRejectApplicantsOtherUsersAndAdministrativeBypass() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();
        for(var other:List.of(applicant,reviewer,account("ADMIN"),account())){
            assertEquals(404,other.send("GET",captainPath(),null,true,null).statusCode());
            assertEquals(404,other.send("GET",captainPath()+"/"+id,null,true,null).statusCode());
        }
        var guest=new Client();assertEquals(401,guest.send("GET",captainPath(),null,false,null).statusCode());
        assertEquals(401,guest.send("GET",captainPath()+"/"+id,null,false,null).statusCode());
    }
    @Test void captainCannotSubstituteAnotherTeamsRequestId() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();var other=account();long second=ready(other,NOW.plusSeconds(1800));
        String path="/me/teams/"+second+"/applications";
        assertEquals(0,data(other.send("GET",path,null,true,null)).get("total").asInt());
        assertEquals(404,other.send("GET",path+"/"+id,null,true,null).statusCode());
        assertEquals(404,captain.send("GET",path,null,true,null).statusCode());
        assertEquals(404,captain.send("GET",captainPath()+"/9223372036854775807",null,true,null).statusCode());
    }
    @Test void captainHistoryRemainsReadableAfterBlockAndSourceArchive() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();block(applicant,captain.user);
        db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertEquals(200,captain.send("GET",captainPath()+"/"+id,null,true,null).statusCode());
        assertEquals(1,data(captain.send("GET",captainPath(),null,true,null)).get("total").asInt());
    }
    @Test void captainMayReadDissolvedTeamHistoryWithoutRestoringMembership() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();
        data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",4,"reason","演示解散"),true,key()));
        assertEquals(200,captain.send("GET",captainPath()+"/"+id,null,true,null).statusCode());assertEquals(0,members());
    }
    @Test void captainReadsDoNotWriteEventsNoticesVersionsOrRequestState() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();
        for(int i=0;i<3;i++){assertEquals(200,captain.send("GET",captainPath(),null,false,null).statusCode());assertEquals(200,captain.send("GET",captainPath()+"/"+id,null,false,null).statusCode());}
        assertEquals(1,events(id));assertEquals(1,notices(id,"PENDING"));assertEquals(1,pending());assertEquals(1,members());
        assertEquals(4,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,team));assertEquals("PENDING",own(applicant,id).get("state").asText());
    }
    @Test void captainPaginationIncludesWithdrawnHistoryInStableOrder() throws Exception {
        long first=submit(applicant,key()).get("id").asLong();data(applicant.send("POST","/me/team-applications/"+first+"/withdraw",withdrawBody(),true,key()));
        long second=submit(applicant,key()).get("id").asLong();
        var page=data(captain.send("GET",captainPath()+"?page=1&size=1",null,true,null));assertEquals(2,page.get("total").asInt());assertEquals(second,page.get("items").get(0).get("id").asLong());
        page=data(captain.send("GET",captainPath()+"?page=2&size=1",null,true,null));assertEquals(first,page.get("items").get(0).get("id").asLong());assertEquals("WITHDRAWN",page.get("items").get(0).get("state").asText());
        assertEquals(0,data(captain.send("GET",captainPath()+"?page=3&size=1",null,true,null)).get("items").size());
    }
    @Test void captainDetailReadsWithdrawalChangesAndReason() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();assertEquals("PENDING",data(captain.send("GET",captainPath()+"/"+id,null,true,null)).get("application").get("state").asText());
        data(applicant.send("POST","/me/team-applications/"+id+"/withdraw",withdrawBody(),true,key()));
        var result=data(captain.send("GET",captainPath()+"/"+id,null,true,null));assertEquals("WITHDRAWN",result.get("application").get("state").asText());assertEquals(2,result.get("application").get("version").asInt());assertEquals(withdrawBody().get("reason"),result.get("closeReason").asText());
    }
    @Test void captainDeadlineFlagDoesNotPretendToCloseTheIntent() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();when(clock.instant()).thenReturn(NOW.plusSeconds(1800));
        var result=data(captain.send("GET",captainPath()+"/"+id,null,true,null)).get("application");assertTrue(result.get("deadlinePassed").asBoolean());assertEquals("PENDING",result.get("state").asText());assertEquals(1,pending());
    }
    @Test void captainReadsRejectUnknownDuplicateAndInvalidParameters() throws Exception {
        for(String query:List.of("?page=0","?size=51","?size=0","?page=1&page=2","?role=ADMIN","?page=","?state=PENDING"))assertEquals(400,captain.send("GET",captainPath()+query,null,true,null).statusCode());
        for(String suffix:List.of("/0","/-1","/9223372036854775808","/1?includePrivate=true"))assertEquals(400,captain.send("GET",captainPath()+suffix,null,true,null).statusCode());
        assertEquals(400,captain.send("GET","/me/teams/0/applications",null,true,null).statusCode());
    }

    @Test void submissionBindsReviewedPositionWithoutJoiningOrReservingASeat() throws Exception {
        var result=submit(applicant,key());long id=result.get("id").asLong();assertEquals("PENDING",result.get("state").asText());
        var own=own(applicant,id);assertEquals("DESIGN",own.get("positionCode").asText());assertEquals(3,own.get("recruitmentVersion").asInt());
        assertEquals(NOW.plusSeconds(1800).toString(),own.get("expiresAt").asText());assertFalse(own.get("deadlinePassed").asBoolean());assertTrue(own.get("recruitmentAvailable").asBoolean());
        assertFalse(own.has("recipientId"));assertFalse(own.has("applicantId"));assertFalse(own.has("submissionId"));
        assertEquals(1,members());assertEquals(4,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,team));assertEquals(1,pending());assertEquals(1,events(id));assertEquals(1,notices(id,"PENDING"));
    }
    @Test void ownListIsPrivateAndAdminHasNoApplicantPrivilege() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();var admin=account("ADMIN");
        assertEquals(1,data(applicant.send("GET","/me/team-applications",null,true,null)).get("total").asInt());
        for(var other:List.of(captain,reviewer,admin)){
            assertEquals(404,other.send("GET","/me/team-applications/"+id,null,true,null).statusCode());assertEquals(0,data(other.send("GET","/me/team-applications",null,true,null)).get("total").asInt());
            assertEquals(404,other.send("POST","/me/team-applications/"+id+"/withdraw",withdrawBody(),true,key()).statusCode());
        }
        assertEquals(401,new Client().send("GET","/me/team-applications/"+id,null,false,null).statusCode());
    }
    @Test void csrfAndIdempotencyKeyAreRequired() throws Exception {
        assertEquals(403,applicant.send("POST",applyPath(),body(),false,key()).statusCode());assertEquals(400,applicant.send("POST",applyPath(),body(),true,null).statusCode());assertEquals(0,pending());
    }
    @Test void strictBodyAndQueriesCannotSupplyActorOrRole() throws Exception {
        var b=body();b.put("actor",captain.user);assertEquals(400,applicant.send("POST",applyPath(),b,true,key()).statusCode());
        b=body();b.put("eligibilityAcknowledged",false);assertEquals(400,applicant.send("POST",applyPath(),b,true,key()).statusCode());
        b=body();b.put("message"," ");assertEquals(400,applicant.send("POST",applyPath(),b,true,key()).statusCode());
        b=body();b.put("message","长".repeat(801));assertEquals(400,applicant.send("POST",applyPath(),b,true,key()).statusCode());
        assertEquals(400,applicant.send("POST",applyPath()+"?role=ADMIN",body(),true,key()).statusCode());assertEquals(400,applicant.send("GET","/me/team-applications?page=1&page=2",null,true,null).statusCode());
    }
    @Test void staleRecruitmentAndUnknownPositionAreRejected() throws Exception {
        var b=body();b.put("expectedRecruitmentVersion",2);assertCode(sendApply(applicant,b,key()),409,"RECRUITMENT_CHANGED");
        b=body();b.put("positionCode","UNKNOWN");assertCode(sendApply(applicant,b,key()),409,"POSITION_UNAVAILABLE");assertEquals(0,pending());
    }
    @Test void captainCannotApplyToOwnTeam() throws Exception {assertCode(sendApply(captain,body(),key()),409,"SELF_APPLICATION");}
    @Test void applicationAcceptsExistingEditorGeneratedMixedCasePositionCodes() throws Exception {
        String code="P_ab12cd34-ef56";
        db.update("UPDATE team_positions SET code=? WHERE team_id=? AND code='DESIGN'",code,team);
        db.update("UPDATE team_submission_positions SET code=? WHERE submission_id IN (SELECT id FROM team_recruitment_submissions WHERE team_id=?) AND code='DESIGN'",code,team);
        var input=body();input.put("positionCode",code);
        long id=data(sendApply(applicant,input,key())).get("id").asLong();
        assertEquals(code,own(applicant,id).get("positionCode").asText());assertEquals(1,pending());assertEquals(1,members());
    }
    @Test void occupiedScopeCannotSubmitAnotherApplication() throws Exception {
        ready(applicant,NOW.plusSeconds(1800));assertCode(sendApply(applicant,body(),key()),409,"ACTIVE_SCOPE_CONFLICT");assertEquals(0,pending());
    }
    @Test void roleSeatsAndDeclaredHardSkillsAreChecked() throws Exception {
        var b=body();b.put("positionCode","DEV");assertCode(sendApply(applicant,b,key()),409,"POSITION_FULL");
        db.update("DELETE FROM user_skills WHERE user_id=?",applicant.user);assertCode(sendApply(applicant,body(),key()),409,"SKILL_REQUIREMENTS_NOT_MET");assertEquals(0,pending());
    }
    @Test void unapprovedAndSuspendedTargetsAreUnavailable() throws Exception {
        db.update("UPDATE teams SET approved_submission_id=NULL WHERE id=?",team);assertEquals(404,sendApply(applicant,body(),key()).statusCode());
        db.update("UPDATE teams SET approved_submission_id=(SELECT id FROM team_recruitment_submissions WHERE team_id=? AND state='APPROVED') WHERE id=?",team,team);
        db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);assertEquals(404,sendApply(applicant,body(),key()).statusCode());assertEquals(0,pending());
    }
    @Test void closedRecruitmentCannotReceiveNewIntent() throws Exception {
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE team_id=?",Timestamp.from(NOW),team);assertEquals(404,sendApply(applicant,body(),key()).statusCode());
    }
    @Test void eitherBlockDirectionPreventsNewApplication() throws Exception {
        for(var owner:List.of(applicant,captain)){
            long target=owner==applicant?captain.user:applicant.user;block(owner,target);
            assertCode(sendApply(applicant,body(),key()),409,"INTERACTION_UNAVAILABLE");data(owner.send("DELETE","/me/blocks/"+target,null,true,null));
        }
        assertEquals(0,pending());
    }
    @Test void blockOperationsAreIdempotentPrivateAndDoNotChangeMembership() throws Exception {
        block(applicant,captain.user);block(applicant,captain.user);var page=data(applicant.send("GET","/me/blocks",null,true,null));assertEquals(1,page.get("total").asInt());assertFalse(page.get("items").get(0).has("email"));
        assertEquals(0,data(captain.send("GET","/me/blocks",null,true,null)).get("total").asInt());assertEquals(1,members());
        for(int i=0;i<2;i++)assertFalse(data(applicant.send("DELETE","/me/blocks/"+captain.user,null,true,null)).get("blocked").asBoolean());assertEquals(0,data(applicant.send("GET","/me/blocks",null,true,null)).get("total").asInt());
    }
    @Test void blockCrudChecksSelfCsrfAndInput() throws Exception {
        assertEquals(400,applicant.send("PUT","/me/blocks/"+applicant.user,null,true,null).statusCode());assertEquals(403,applicant.send("PUT","/me/blocks/"+captain.user,null,false,null).statusCode());
        assertEquals(400,applicant.send("PUT","/me/blocks/"+captain.user,Map.of("owner",captain.user),true,null).statusCode());assertEquals(400,applicant.send("GET","/me/blocks?owner=1",null,true,null).statusCode());
        assertEquals(404,applicant.send("PUT","/me/blocks/9223372036854775807",null,true,null).statusCode());
    }
    @Test void currentAdultGuardCannotBeBypassedByStoredSession() throws Exception {
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",applicant.user);assertCode(sendApply(applicant,body(),key()),403,"AGE_FLOW_UNAVAILABLE");
    }
    @Test void sameKeyReplayIsHistoricalAndChangedContentConflicts() throws Exception {
        String k=key();var first=submit(applicant,k);assertEquals(first,submit(applicant,k));var b=body();b.put("message","不同说明");assertCode(sendApply(applicant,b,k),409,"IDEMPOTENCY_CONFLICT");
        block(captain,applicant.user);assertEquals(first,submit(applicant,k));assertEquals(1,pending());assertEquals(1,notices(first.get("id").asLong(),"PENDING"));
    }
    @Test void differentKeysStillCannotCreateTwoPendingRequests() throws Exception {
        submit(applicant,key());assertCode(sendApply(applicant,body(),key()),409,"APPLICATION_PENDING");assertEquals(1,pending());
    }
    @Test void concurrentDifferentKeysHaveOnePendingWinner() throws Exception {
        var results=race(()->sendApply(applicant,body(),key()).statusCode(),()->sendApply(applicant,body(),key()).statusCode());assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(1,pending());assertEquals(1,members());
    }
    @Test void concurrentSameKeyReturnsOneReceiptWithoutDuplicateNotice() throws Exception {
        String k=key();var results=race(()->sendApply(applicant,body(),k).statusCode(),()->sendApply(applicant,body(),k).statusCode());assertEquals(List.of(200,200),results);assertEquals(1,pending());
        long id=db.queryForObject("SELECT id FROM team_requests WHERE team_id=?",Long.class,team);assertEquals(1,events(id));assertEquals(1,notices(id,"PENDING"));
    }
    @Test void pendingIntentsFromDifferentPeopleDoNotReserveSeats() throws Exception {
        var other=account();skill(other);submit(applicant,key());submit(other,key());assertEquals(2,pending());assertEquals(1,members());
    }
    @Test void blockRacingApplicationSerializesWithoutDeadlock() throws Exception {
        var results=race(()->sendApply(applicant,body(),key()).statusCode(),()->captain.send("PUT","/me/blocks/"+applicant.user,null,true,null).statusCode());
        assertTrue(Set.of(200,409).contains(results.get(0)));assertEquals(200,results.get(1));assertEquals(results.get(0)==200?1:0,pending());assertCode(sendApply(applicant,body(),key()),409,"INTERACTION_UNAVAILABLE");
    }
    @Test void withdrawReleasesOnlyPendingIntentAndPreservesHistory() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();var receipt=withdraw(applicant,id,key());assertEquals("WITHDRAWN",receipt.get("state").asText());assertEquals(2,receipt.get("version").asInt());
        assertEquals(0,pending());assertEquals(1,members());assertEquals(2,events(id));assertEquals("测试主动撤回",own(applicant,id).get("closeReason").asText());assertEquals(1,notices(id,"WITHDRAWN"));
        assertNotEquals(id,submit(applicant,key()).get("id").asLong());
    }
    @Test void withdrawalRemainsAvailableWhenBlockedAndSourceArchived() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();block(captain,applicant.user);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertFalse(own(applicant,id).get("recruitmentAvailable").asBoolean());assertEquals("WITHDRAWN",withdraw(applicant,id,key()).get("state").asText());assertEquals(0,pending());
    }
    @Test void dissolutionEndsPendingApplicationAndPreservesItsPrivateHistory() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",4,"reason","测试解散"),true,key()));
        assertEquals("INVALIDATED",own(applicant,id).get("state").asText());assertEquals(2,events(id));assertEquals(0,pending());assertEquals(0,members());
    }
    @Test void withdrawalReplayAndTerminalGuardsAreIdempotent() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();String k=key();var first=withdraw(applicant,id,k);assertEquals(first,withdraw(applicant,id,k));
        assertCode(applicant.send("POST","/me/team-applications/"+id+"/withdraw",withdrawBody(),true,key()),409,"APPLICATION_CHANGED");assertEquals(2,events(id));
    }
    @Test void deadlineProjectionDoesNotPretendToHaveAutomaticallyClosedTheRequest() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();db.update("UPDATE team_requests SET expires_at=? WHERE id=?",Timestamp.from(NOW.plusSeconds(1)),id);when(clock.instant()).thenReturn(NOW.plusSeconds(2));
        var view=own(applicant,id);assertTrue(view.get("deadlinePassed").asBoolean());assertEquals("PENDING",view.get("state").asText());assertEquals("WITHDRAWN",withdraw(applicant,id,key()).get("state").asText());
    }
    @Test void submissionNoticeFailureRollsBackIntentPendingAuditAndReceipt() throws Exception {
        NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled application failure")).doCallRealMethod().when(target).publishTeamApplication(eq(captain.user),eq(scope),eq(revision),anyLong(),eq("PENDING"));
        String k=key();assertEquals(500,sendApply(applicant,body(),k).statusCode());assertEquals(0,pending());assertEquals(0,requestCount());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_APPLICATION_SUBMIT'",Integer.class,applicant.user));submit(applicant,k);
    }
    @Test void withdrawalNoticeFailureRollsBackStatePendingAndEvent() throws Exception {
        long id=submit(applicant,key()).get("id").asLong();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled withdrawal failure")).doCallRealMethod().when(target).publishTeamApplication(captain.user,scope,revision,id,"WITHDRAWN");
        String k=key();assertEquals(500,applicant.send("POST","/me/team-applications/"+id+"/withdraw",withdrawBody(),true,k).statusCode());assertEquals("PENDING",own(applicant,id).get("state").asText());assertEquals(1,pending());assertEquals(1,events(id));withdraw(applicant,id,k);
    }

    Map<String,Object> body(){return new HashMap<>(Map.of("expectedRecruitmentVersion",3,"positionCode","DESIGN","message","申请演示，不是真实资格证明","eligibilityAcknowledged",true));}
    Map<String,Object> withdrawBody(){return Map.of("expectedVersion",1,"reason","测试主动撤回");}
    String applyPath(){return "/teams/"+team+"/applications";}
    HttpResponse<String> sendApply(Client c,Object b,String k)throws Exception{return c.send("POST",applyPath(),b,true,k);}
    JsonNode submit(Client c,String k)throws Exception{return data(sendApply(c,body(),k));}
    JsonNode own(Client c,long id)throws Exception{return data(c.send("GET","/me/team-applications/"+id,null,true,null));}
    JsonNode withdraw(Client c,long id,String k)throws Exception{return data(c.send("POST","/me/team-applications/"+id+"/withdraw",withdrawBody(),true,k));}
    void block(Client c,long target)throws Exception{assertTrue(data(c.send("PUT","/me/blocks/"+target,null,true,null)).get("blocked").asBoolean());}
    int pending(){return db.queryForObject("SELECT COUNT(*) FROM pending_team_requests p JOIN teams t ON t.id=p.team_id WHERE t.scope_id=?",Integer.class,scope);}
    int requestCount(){return db.queryForObject("SELECT COUNT(*) FROM team_requests WHERE scope_id=?",Integer.class,scope);}
    int members(){return db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,team);}
    int events(long id){return db.queryForObject("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",Integer.class,id);}
    int notices(long id,String state){return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_key=?",Integer.class,"team-application:"+id+":"+state);}
    void assertCode(HttpResponse<String> r,int status,String code){assertEquals(status,r.statusCode(),r.body());assertEquals(code,json.readTree(r.body()).get("code").asText());}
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
    Client account(String...roles)throws Exception{var c=new Client();c.token();String email="application-"+key()+"@example.invalid";c.user=data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化申请演示","ageBand","ADULT"),true,null)).get("id").asLong();users.add(c.user);for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true,null));c.token();return c;}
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
        series=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,'自动化申请系列（非真实）','演示，非主办方')",captain.user);
        event=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'test','非真实届次')",series,captain.user);
        scope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,captain.user);
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化申请赛事（非真实）','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,captain.user,Timestamp.from(NOW.plusSeconds(3600)));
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
