package com.competitionpartner;

import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.service.TeamService;
import java.net.*;
import java.net.http.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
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
class RecruitmentRevisionApiIT {
    static final Instant NOW=Instant.parse("2026-11-12T06:00:00Z");
    static final String PASSWORD="Invitation-isolated-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notifications;
    @MockitoSpyBean TeamService teamService;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    Client captain,reviewer,applicant;
    long series,event,scope,revision,team,javaSkill;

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

    long version()throws Exception{return data(captain.send("GET","/me/teams/"+team,null,false,null)).get("version").asLong();}
    HttpResponse<String> begin(long version,String key)throws Exception{return captain.send("POST","/me/teams/"+team+"/recruitment-draft/revise",Map.of("expectedVersion",version),true,key);}
    JsonNode published()throws Exception{return data(captain.send("GET","/teams/"+team,null,false,null));}
    Map<String,Object> saveBody(String goal)throws Exception {
        var d=data(captain.send("GET","/me/teams/"+team+"/recruitment-draft",null,false,null));var t=d.get("team");
        var positions=json.createArrayNode();for(var item:d.get("positions")){var p=(tools.jackson.databind.node.ObjectNode)item.deepCopy();p.remove("id");p.remove("memberCount");positions.add(p);}
        return Map.of("expectedVersion",t.get("version").asLong(),"content",Map.of("expectedCompetitionRevisionId",revision,"name",t.get("name").asText(),"goal",goal,"capacity",t.get("capacity").asInt(),"recruitmentDeadline",t.get("recruitmentDeadline").asText(),"eligibilityAcknowledged",true),"cooperationMode",d.get("cooperationMode").asText(),"captainPositionCode",d.get("captainPositionCode").asText(),"positions",positions);
    }
    JsonNode saved(String goal)throws Exception{return data(captain.send("PUT","/me/teams/"+team+"/recruitment-draft",saveBody(goal),true,key()));}
    long submit()throws Exception{return data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",version(),"eligibilityAcknowledged",true),true,key())).get("id").asLong();}
    void claim(long submission)throws Exception{data(reviewer.send("POST","/admin/team-recruitment-submissions/"+submission+"/claim",Map.of("expectedVersion",1),true,key()));}
    void approve(long submission)throws Exception{data(reviewer.send("POST","/admin/team-recruitment-submissions/"+submission+"/approve",Map.of("expectedVersion",2,"reason","合成复审非真实运营核实","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key()));}
    @Test void openingAndEditingKeepOldPublicSnapshotUntilSubmission()throws Exception {
        var old=published();long base=db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team);
        var opened=data(begin(version(),key()));assertEquals(Long.toString(base),opened.get("baseSubmissionId").asText());
        assertEquals(old,published());assertEquals("DRAFT",data(captain.send("GET","/me/teams/"+team,null,false,null)).get("reviewStatus").asText());
        saved("私有修订目标不应提前公开");assertEquals(old,published());long next=submit();
        assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
        assertNull(db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team));
        assertEquals("APPROVED",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,base));
        assertNotEquals(base,next);assertEquals(1,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void approvalPublishesOnlyReplacementAndAllowsAnotherRevision()throws Exception {
        data(begin(version(),key()));saved("复审通过后的合成目标");long next=submit();claim(next);approve(next);
        assertEquals("复审通过后的合成目标",published().get("team").get("goal").asText());
        assertEquals("APPROVED",data(captain.send("GET","/me/teams/"+team,null,false,null)).get("reviewStatus").asText());
        assertEquals(Long.toString(next),data(begin(version(),key())).get("baseSubmissionId").asText());
    }
    @Test void withdrawalNeverRestoresOldPublication()throws Exception {
        data(begin(version(),key()));long next=submit();data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions/"+next+"/withdraw",Map.of("expectedVersion",version(),"reason","合成撤回"),true,key()));
        assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());saved("撤回后保留私有工作稿");
        assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
    }
    @Test void rejectionNeverRestoresOldPublicationAndFreshApprovalIsRequired()throws Exception {
        data(begin(version(),key()));long next=submit();claim(next);data(reviewer.send("POST","/admin/team-recruitment-submissions/"+next+"/reject",Map.of("expectedVersion",2,"reason","合成驳回"),true,key()));
        assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());saved("驳回后修订的合成目标");long fresh=submit();claim(fresh);approve(fresh);assertEquals("驳回后修订的合成目标",published().get("team").get("goal").asText());
    }
    @Test void closedRecruitmentStaysClosedThroughRevisionAndApproval()throws Exception {
        data(captain.send("POST","/me/teams/"+team+"/close-recruitment",Map.of("expectedVersion",version(),"reason","合成关闭"),true,key()));
        data(begin(version(),key()));saved("关闭状态下的合成修订");long next=submit();claim(next);approve(next);
        assertEquals("CLOSED",db.queryForObject("SELECT recruitment_status FROM teams WHERE id=?",String.class,team));assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
    }
    @Test void pendingOldRequestStillJoinsWhileDraftIsPrivateAndMembersRemainOnSubmission()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();data(begin(version(),key()));
        data(captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","按旧已审条件同意","eligibilityAcknowledged",true),true,key()));
        assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));long next=submit();
        assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));claim(next);approve(next);assertEquals(2,published().get("team").get("memberCount").asInt());
    }
    @Test void sameKeyReplayAndDifferentKeyRaceDoNotDuplicateRevisionOrNotice()throws Exception {
        long v=version();String k=key();assertEquals(List.of(200,200),race(()->begin(v,k).statusCode(),()->begin(v,k).statusCode()));
        data(begin(v,k));assertEquals(1,count("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind='TEAM_RECRUITMENT_REVISION'",scope));
        assertEquals(409,begin(v+1,k).statusCode());assertEquals(409,begin(version(),key()).statusCode());
    }
    @Test void notificationFailureRollsBackAndSameKeyRetrySucceeds()throws Exception {
        long v=version();String k=key();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled revision notice failure")).doCallRealMethod().when(target).publishRecruitmentRevision(captain.user,scope,revision,team,v+1);
        assertEquals(500,begin(v,k).statusCode());assertEquals(v,version());assertNull(db.queryForObject("SELECT recruitment_edit_base_id FROM teams WHERE id=?",Long.class,team));
        data(begin(v,k));assertNotNull(db.queryForObject("SELECT recruitment_edit_base_id FROM teams WHERE id=?",Long.class,team));
    }
    @Test void onlyCurrentCaptainWithCsrfMayOpenRevision()throws Exception {
        long v=version();assertEquals(403,captain.send("POST","/me/teams/"+team+"/recruitment-draft/revise",Map.of("expectedVersion",v),false,key()).statusCode());
        for(var other:List.of(applicant,reviewer,account("ADMIN")))assertEquals(404,other.send("POST","/me/teams/"+team+"/recruitment-draft/revise",Map.of("expectedVersion",v),true,key()).statusCode());
        assertEquals(400,begin(v,null).statusCode());assertEquals(409,begin(v-1,key()).statusCode());
        assertEquals(400,captain.send("POST","/me/teams/"+team+"/recruitment-draft/revise?role=ADMIN",Map.of("expectedVersion",v),true,key()).statusCode());
        assertEquals(400,captain.send("POST","/me/teams/"+team+"/recruitment-draft/revise",Map.of("expectedVersion",v,"actorId",captain.user),true,key()).statusCode());
    }
    @Test void endedTeamsCannotOpenAndHistoricalReplayCannotRestoreThem()throws Exception {
        long v=version();String k=key();data(begin(v,k));data(captain.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",version(),"reason","合成解散"),true,key()));
        data(begin(v,k));assertEquals(409,begin(version(),key()).statusCode());assertEquals("DISSOLVED",db.queryForObject("SELECT lifecycle FROM teams WHERE id=?",String.class,team));assertEquals(0,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }

    @Test void submittedRevisionBlocksOldRequestEvenAfterFreshApproval()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();data(begin(version(),key()));long next=submit();
        var body=Map.of("expectedVersion",1,"reason","旧申请不能沿用","eligibilityAcknowledged",true);
        assertEquals(409,captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",body,true,key()).statusCode());
        claim(next);approve(next);assertEquals(409,captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",body,true,key()).statusCode());
        assertEquals("PENDING",db.queryForObject("SELECT state FROM team_requests WHERE id=?",String.class,request));assertEquals(1,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    JsonNode filtered(Client actor,String query)throws Exception {
        return data(actor.send("GET","/me/team-applications"+query,null,false,null));
    }
    void withdrawRequest(long id)throws Exception {
        data(applicant.send("POST","/me/team-applications/"+id+"/withdraw",Map.of("expectedVersion",1,"reason","合成筛选夹具撤回"),true,key()));
    }
    @Test void applicationStatusDefaultIsAllAndClosedIsNotPending()throws Exception {
        long old=data(apply(applicant,team)).get("id").asLong();withdrawRequest(old);
        long pending=data(apply(applicant,team)).get("id").asLong();
        assertEquals(filtered(applicant,""),filtered(applicant,"?status=ALL"));
        assertEquals(2,filtered(applicant,"?status=ALL").get("total").asInt());
        var open=filtered(applicant,"?status=PENDING");assertEquals(1,open.get("total").asInt());assertEquals(pending,open.get("items").get(0).get("id").asLong());
        var closed=filtered(applicant,"?status=CLOSED");assertEquals(1,closed.get("total").asInt());assertEquals(old,closed.get("items").get(0).get("id").asLong());
        assertEquals("WITHDRAWN",closed.get("items").get(0).get("state").asText());
    }
    @Test void overdueUsesExactDeadlineAndDoesNotPretendToBeClosed()throws Exception {
        long id=data(apply(applicant,team)).get("id").asLong();
        when(clock.instant()).thenReturn(NOW.plusSeconds(1800).minusNanos(1000));assertEquals(0,filtered(applicant,"?status=OVERDUE").get("total").asInt());
        when(clock.instant()).thenReturn(NOW.plusSeconds(1800));
        var due=filtered(applicant,"?status=OVERDUE");assertEquals(1,due.get("total").asInt());assertEquals(id,due.get("items").get(0).get("id").asLong());
        assertTrue(due.get("items").get(0).get("deadlinePassed").asBoolean());assertEquals("PENDING",due.get("items").get(0).get("state").asText());
        assertEquals(1,filtered(applicant,"?status=PENDING").get("total").asInt());assertEquals(0,filtered(applicant,"?status=CLOSED").get("total").asInt());
        assertEquals(1,count("SELECT COUNT(*) FROM pending_team_requests WHERE request_id=?",id));
    }
    @Test void filteringPrecedesPaginationAndCountsUseTheSamePredicate()throws Exception {
        long first=data(apply(applicant,team)).get("id").asLong();
        var other=account();long secondTeam=ready(other,NOW.plusSeconds(2000));
        long second=data(apply(applicant,secondTeam)).get("id").asLong();when(clock.instant()).thenReturn(NOW.plusSeconds(1800));
        var due=filtered(applicant,"?status=OVERDUE&size=1&page=1");assertEquals(1,due.get("total").asInt());assertEquals(first,due.get("items").get(0).get("id").asLong());
        var empty=filtered(applicant,"?status=OVERDUE&size=1&page=2");assertEquals(1,empty.get("total").asInt());assertTrue(empty.get("items").isEmpty());
        var one=filtered(applicant,"?status=PENDING&size=1&page=1");var two=filtered(applicant,"?status=PENDING&size=1&page=2");
        assertEquals(2,one.get("total").asInt());assertEquals(2,two.get("total").asInt());assertEquals(second,one.get("items").get(0).get("id").asLong());assertEquals(first,two.get("items").get(0).get("id").asLong());
    }
    @Test void applicationFiltersRemainActorScopedAndNeverIncludeInvitations()throws Exception {
        long id=data(apply(applicant,team)).get("id").asLong();withdrawRequest(id);invite(applicant);
        for(var status:List.of("ALL","PENDING","OVERDUE","CLOSED")) {
            assertEquals(0,filtered(captain,"?status="+status).get("total").asInt());
            assertEquals(0,filtered(reviewer,"?status="+status).get("total").asInt());
        }
        assertEquals(1,filtered(applicant,"?status=ALL").get("total").asInt());assertEquals(1,filtered(applicant,"?status=CLOSED").get("total").asInt());
        assertEquals(0,filtered(applicant,"?status=PENDING").get("total").asInt());
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET","/me/team-applications?status=OVERDUE",null,false,null).statusCode());
    }
    @Test void hiddenSourceStillLeavesOwnFilteredHistoryReadable()throws Exception {
        long id=data(apply(applicant,team)).get("id").asLong();db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);
        var row=filtered(applicant,"?status=PENDING").get("items").get(0);assertEquals(id,row.get("id").asLong());assertFalse(row.get("recruitmentCurrent").asBoolean());
        assertFalse(row.get("recruitmentAvailable").asBoolean());assertEquals(1,filtered(applicant,"?status=PENDING").get("total").asInt());
    }
    @Test void statusFiltersRejectUnknownDuplicateEmptyAndMisplacedParameters()throws Exception {
        for(var query:List.of("?status=BAD","?status=pending","?status=","?status=ALL&status=CLOSED","?status=ALL&role=ADMIN","?status=%27%20OR%201%3D1--"))
            assertEquals(400,applicant.send("GET","/me/team-applications"+query,null,false,null).statusCode(),query);
        long id=data(apply(applicant,team)).get("id").asLong();assertEquals(400,applicant.send("GET","/me/team-applications/"+id+"?status=ALL",null,false,null).statusCode());
    }
    @Test void repeatedOverdueReadsDoNotWriteRequestVersionAuditNotificationsOrPendingOccupancy()throws Exception {
        long id=data(apply(applicant,team)).get("id").asLong();when(clock.instant()).thenReturn(NOW.plusSeconds(1800));
        int events=count("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",id),notices=count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope);
        for(var status:List.of("ALL","PENDING","OVERDUE","CLOSED"))filtered(applicant,"?status="+status);
        assertEquals(1,db.queryForObject("SELECT version FROM team_requests WHERE id=?",Integer.class,id));assertEquals("PENDING",db.queryForObject("SELECT state FROM team_requests WHERE id=?",String.class,id));
        assertEquals(events,count("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",id));assertEquals(notices,count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope));assertEquals(1,count("SELECT COUNT(*) FROM pending_team_requests WHERE request_id=?",id));
    }
    JsonNode managedFilter(Client actor,long target,String query)throws Exception{return data(actor.send("GET","/me/teams/"+target+"/applications"+query,null,false,null));}
    @Test void captainDefaultAndStatusFiltersKeepMinimalRequestSummaries()throws Exception {
        long closed=data(apply(applicant,team)).get("id").asLong();withdrawRequest(closed);long open=data(apply(applicant,team)).get("id").asLong();
        assertEquals(managedFilter(captain,team,""),managedFilter(captain,team,"?status=ALL"));assertEquals(2,managedFilter(captain,team,"?status=ALL").get("total").asInt());
        var pending=managedFilter(captain,team,"?status=PENDING");assertEquals(1,pending.get("total").asInt());assertEquals(open,pending.get("items").get(0).get("id").asLong());
        var done=managedFilter(captain,team,"?status=CLOSED");assertEquals(1,done.get("total").asInt());assertEquals(closed,done.get("items").get(0).get("id").asLong());
        assertFalse(pending.get("items").get(0).has("message"));assertFalse(pending.get("items").get(0).has("applicantId"));assertFalse(pending.get("items").get(0).has("email"));
    }
    @Test void captainOverdueFilterUsesExactDeadlineAndDoesNotWrite()throws Exception {
        long id=data(apply(applicant,team)).get("id").asLong();when(clock.instant()).thenReturn(NOW.plusSeconds(1800).minusNanos(1000));assertEquals(0,managedFilter(captain,team,"?status=OVERDUE").get("total").asInt());
        int events=count("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",id),notices=count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope);
        when(clock.instant()).thenReturn(NOW.plusSeconds(1800));var due=managedFilter(captain,team,"?status=OVERDUE");assertEquals(1,due.get("total").asInt());assertTrue(due.get("items").get(0).get("deadlinePassed").asBoolean());assertEquals("PENDING",due.get("items").get(0).get("state").asText());
        assertEquals(1,managedFilter(captain,team,"?status=PENDING").get("total").asInt());assertEquals(0,managedFilter(captain,team,"?status=CLOSED").get("total").asInt());assertEquals(1,count("SELECT COUNT(*) FROM pending_team_requests WHERE request_id=?",id));
        assertEquals(1,db.queryForObject("SELECT version FROM team_requests WHERE id=?",Integer.class,id));assertEquals(events,count("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",id));assertEquals(notices,count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope));
    }
    @Test void captainFilteringPrecedesPaginationAndDoesNotMixOtherTeams()throws Exception {
        long open=data(apply(applicant,team)).get("id").asLong();var candidate=account();skill(candidate);long closed=data(apply(candidate,team)).get("id").asLong();
        data(captain.send("POST","/me/teams/"+team+"/applications/"+closed+"/reject",Map.of("expectedVersion",1,"reason","合成筛选拒绝"),true,key()));
        var other=account();long otherTeam=ready(other,NOW.plusSeconds(1900));data(apply(applicant,otherTeam));
        var pending=managedFilter(captain,team,"?status=PENDING&size=1");assertEquals(1,pending.get("total").asInt());assertEquals(open,pending.get("items").get(0).get("id").asLong());
        var empty=managedFilter(captain,team,"?status=PENDING&size=1&page=2");assertEquals(1,empty.get("total").asInt());assertTrue(empty.get("items").isEmpty());
        assertEquals(2,managedFilter(captain,team,"?status=ALL").get("total").asInt());assertEquals(closed,managedFilter(captain,team,"?status=CLOSED").get("items").get(0).get("id").asLong());
        assertEquals(404,captain.send("GET","/me/teams/"+otherTeam+"/applications?status=ALL",null,false,null).statusCode());
    }
    @Test void captainFiltersDoNotGrantApplicantsModeratorsOrAdministratorsAccess()throws Exception {
        data(apply(applicant,team));for(var actor:List.of(applicant,reviewer,account("ADMIN"),account()))for(var status:List.of("ALL","PENDING","OVERDUE","CLOSED"))assertEquals(404,actor.send("GET","/me/teams/"+team+"/applications?status="+status,null,false,null).statusCode());
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET","/me/teams/"+team+"/applications?status=OVERDUE",null,false,null).statusCode());
    }
    @Test void captainFiltersKeepHistoryWhenTheSourceIsHiddenAndExcludeInvitations()throws Exception {
        long id=data(apply(applicant,team)).get("id").asLong();withdrawRequest(id);invite(applicant);db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);
        assertEquals(1,managedFilter(captain,team,"?status=ALL").get("total").asInt());assertEquals(1,managedFilter(captain,team,"?status=CLOSED").get("total").asInt());assertEquals(0,managedFilter(captain,team,"?status=PENDING").get("total").asInt());
    }
    @Test void captainFiltersRejectUnknownDuplicateEmptyAndNonListParameters()throws Exception {
        for(var query:List.of("?status=","?status=pending","?status=BAD","?status=ALL&status=CLOSED","?status=ALL&actor=1","?status=%27%20OR%201%3D1--"))assertEquals(400,captain.send("GET","/me/teams/"+team+"/applications"+query,null,false,null).statusCode());
        long id=data(apply(applicant,team)).get("id").asLong();assertEquals(400,captain.send("GET","/me/teams/"+team+"/applications/"+id+"?status=ALL",null,false,null).statusCode());
    }
    @Test void transferredCaptainCanFilterWhileTheOriginalCaptainLosesAllFilteredAccess()throws Exception {
        long membership=join();var candidate=account();skill(candidate);data(apply(candidate,team));long change=transfer(membership);
        data(applicant.send("POST","/me/captain-transfers/"+change+"/accept",Map.of("expectedVersion",1,"expectedTeamVersion",5,"reason","合成接任筛选","confirmed",true),true,key()));
        assertEquals(2,managedFilter(applicant,team,"?status=ALL").get("total").asInt());assertEquals(1,managedFilter(applicant,team,"?status=PENDING").get("total").asInt());assertEquals(1,managedFilter(applicant,team,"?status=CLOSED").get("total").asInt());
        for(var status:List.of("ALL","PENDING","OVERDUE","CLOSED"))assertEquals(404,captain.send("GET","/me/teams/"+team+"/applications?status="+status,null,false,null).statusCode());
    }
    void assertRequestView(long request,boolean available,boolean current)throws Exception {
        var own=data(applicant.send("GET","/me/team-applications/"+request,null,false,null));
        assertEquals(available,own.get("recruitmentAvailable").asBoolean());assertEquals(current,own.get("recruitmentCurrent").asBoolean());
        var page=data(applicant.send("GET","/me/team-applications",null,false,null));
        assertEquals(current,page.get("items").get(0).get("recruitmentCurrent").asBoolean());
        var managed=data(captain.send("GET","/me/teams/"+team+"/applications/"+request,null,false,null));
        assertEquals(current,managed.get("recruitmentCurrent").asBoolean());
        assertEquals(3,managed.get("application").get("recruitmentVersion").asLong());
    }
    @Test void requestReadStaysCurrentDuringPrivateRevisionWithoutWritingOrRebinding()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();assertRequestView(request,true,true);
        data(begin(version(),key()));saved("仍然私有的新目标");
        int before=count("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",request);
        int notices=count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope);
        assertRequestView(request,true,true);
        assertEquals(before,count("SELECT COUNT(*) FROM team_request_events WHERE request_id=?",request));
        assertEquals(notices,count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope));
        assertEquals(1,db.queryForObject("SELECT version FROM team_requests WHERE id=?",Integer.class,request));
    }
    @Test void submittingAndWithdrawingRevisionKeepRequestReadUnavailable()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();data(begin(version(),key()));long next=submit();
        assertRequestView(request,false,false);
        data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions/"+next+"/withdraw",Map.of("expectedVersion",version(),"reason","合成撤回复审"),true,key()));
        assertRequestView(request,false,false);assertEquals(1,count("SELECT COUNT(*) FROM pending_team_requests WHERE request_id=?",request));
    }
    @Test void replacementCanBeBrowsedButDoesNotRebindOldRequestAndFreshRequestIsCurrent()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();data(begin(version(),key()));long next=submit();claim(next);approve(next);
        assertRequestView(request,true,false);
        var rejected=captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","旧申请不能换绑","eligibilityAcknowledged",true),true,key());
        assertEquals(409,rejected.statusCode());assertRequestView(request,true,false);
        data(applicant.send("POST","/me/team-applications/"+request+"/withdraw",Map.of("expectedVersion",1,"reason","核对新版后另行申请"),true,key()));
        long newVersion=published().get("team").get("recruitmentVersion").asLong();
        var fresh=data(applicant.send("POST","/teams/"+team+"/applications",Map.of("expectedRecruitmentVersion",newVersion,"positionCode","DESIGN","message","核对新版后主动申请","eligibilityAcknowledged",true),true,key()));
        assertTrue(data(applicant.send("GET","/me/team-applications/"+fresh.get("id").asText(),null,false,null)).get("recruitmentCurrent").asBoolean());
        assertTrue(data(captain.send("GET","/me/teams/"+team+"/applications/"+fresh.get("id").asText(),null,false,null)).get("recruitmentCurrent").asBoolean());
        assertEquals(3,data(applicant.send("GET","/me/team-applications/"+request,null,false,null)).get("recruitmentVersion").asLong());
    }
    @Test void suspendedSourceAndClosedRecruitmentMakeRequestReadUnavailable()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();
        db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);assertRequestView(request,false,false);
        db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);assertRequestView(request,true,true);
        data(captain.send("POST","/me/teams/"+team+"/close-recruitment",Map.of("expectedVersion",version(),"reason","合成关闭"),true,key()));
        assertRequestView(request,false,false);
    }
    @Test void exactRequestDeadlineIsUnavailableWithoutPretendingItWasAutomaticallyClosed()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();when(clock.instant()).thenReturn(NOW.plusSeconds(1800));
        assertRequestView(request,false,false);
        var own=data(applicant.send("GET","/me/team-applications/"+request,null,false,null));
        assertTrue(own.get("deadlinePassed").asBoolean());assertEquals("PENDING",own.get("state").asText());
        assertEquals(1,count("SELECT COUNT(*) FROM pending_team_requests WHERE request_id=?",request));
        assertEquals(404,reviewer.send("GET","/me/teams/"+team+"/applications/"+request,null,false,null).statusCode());
    }
    @Test void revisionCannotSilentlyOmitApprovedPositionWithoutExplicitIntent()throws Exception {
        data(begin(version(),key()));var body=new HashMap<>(saveBody("合成岗位保护"));
        var moved=new HashMap<>(body);moved.put("captainPositionCode","DESIGN");
        assertEquals(409,captain.send("PUT","/me/teams/"+team+"/recruitment-draft",moved,true,key()).statusCode());
        var positions=(tools.jackson.databind.node.ArrayNode)body.get("positions");var only=positions.get(0).deepCopy();
        // Fixture positions are ordered DESIGN, DEV; keep the captain DEV and remove DESIGN.
        for(var p:positions)if(p.get("code").asText().equals("DEV"))only=p.deepCopy();
        ((tools.jackson.databind.node.ObjectNode)only).put("targetCount",3);var kept=json.createArrayNode();kept.add(only);body.put("positions",kept);
        assertEquals(409,captain.send("PUT","/me/teams/"+team+"/recruitment-draft",body,true,key()).statusCode());
        assertEquals(2,count("SELECT COUNT(*) FROM team_positions WHERE team_id=? AND retired_at IS NULL",team));assertEquals(200,captain.send("GET","/teams/"+team,null,false,null).statusCode());
    }
    @Test void concurrentDifferentKeysHaveOnlyOneRevisionWinner()throws Exception {
        long v=version();assertEquals(List.of(200,409),race(()->begin(v,key()).statusCode(),()->begin(v,key()).statusCode()).stream().sorted().toList());
        assertEquals(v+1,version());assertEquals(1,count("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind='TEAM_RECRUITMENT_REVISION'",scope));
    }
    JsonNode draftState()throws Exception{return data(captain.send("GET","/me/teams/"+team+"/recruitment-draft",null,false,null));}
    Object memberState(){return db.queryForList("SELECT id,user_id,position_id,role_snapshot,joined_at,left_at,end_action FROM team_memberships WHERE team_id=? ORDER BY id",team);}
    tools.jackson.databind.node.ObjectNode resized(String goal,int capacity,int dev,int design)throws Exception {
        var body=(tools.jackson.databind.node.ObjectNode)json.valueToTree(saveBody(goal));
        ((tools.jackson.databind.node.ObjectNode)body.get("content")).put("capacity",capacity);
        for(var p:body.get("positions"))((tools.jackson.databind.node.ObjectNode)p).put("targetCount",p.get("code").asText().equals("DEV")?dev:design);
        return body;
    }
    HttpResponse<String> saveInput(Object body,String key)throws Exception{return captain.send("PUT","/me/teams/"+team+"/recruitment-draft",body,true,key);}
    void fullTeam()throws Exception {
        join();var other=account();skill(other);long request=data(apply(other,team)).get("id").asLong();
        data(captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成第三成员","eligibilityAcknowledged",true),true,key()));
    }
    @Test void multiMemberDraftSavesAndPublishesWithoutReassigningMembers()throws Exception {
        join();var members=memberState();var old=published();data(begin(version(),key()));
        saved("多人私有新目标");assertEquals(members,memberState());assertEquals(old,published());
        long next=submit();assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
        claim(next);approve(next);assertEquals("多人私有新目标",published().get("team").get("goal").asText());
        assertEquals(2,published().get("team").get("memberCount").asInt());assertEquals(members,memberState());
    }
    @Test void multiMemberCapacityCannotShrinkBelowActualTotal()throws Exception {
        fullTeam();data(begin(version(),key()));var before=draftState();var members=memberState();
        assertEquals(409,saveInput(resized("不得保存的容量",2,1,1),key()).statusCode());
        assertEquals(before,draftState());assertEquals(members,memberState());
    }
    @Test void occupiedPositionShrinkRollsBackContentAndCanRetrySameKey()throws Exception {
        fullTeam();data(begin(version(),key()));var before=draftState();var members=memberState();
        int notices=count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope),events=count("SELECT COUNT(*) FROM team_draft_events WHERE team_id=?",team);
        int receipts=count("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=?",captain.user);String k=key();
        assertEquals(409,saveInput(resized("不得落库的岗位目标",3,2,1),k).statusCode());
        assertEquals(before,draftState());assertEquals(members,memberState());
        assertEquals(notices,count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope));
        assertEquals(events,count("SELECT COUNT(*) FROM team_draft_events WHERE team_id=?",team));
        assertEquals(receipts,count("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=?",captain.user));
        data(saveInput(resized("修复后的目标",3,1,2),k));assertEquals(members,memberState());
    }
    @Test void multiMemberDraftCannotMoveCaptainOrDeleteHistoricalPosition()throws Exception {
        join();data(begin(version(),key()));var before=draftState();var members=memberState();
        var moved=new HashMap<>(saveBody("移动岗位禁止"));moved.put("captainPositionCode","DESIGN");assertEquals(409,saveInput(moved,key()).statusCode());
        var removed=resized("删除岗位禁止",3,3,1);var kept=json.createArrayNode();for(var p:removed.get("positions"))if(p.get("code").asText().equals("DEV"))kept.add(p);
        removed.set("positions",kept);assertEquals(409,saveInput(removed,key()).statusCode());
        assertEquals(before,draftState());assertEquals(members,memberState());
    }
    @Test void multiMemberSaveStillRequiresCurrentCaptain()throws Exception {
        join();data(begin(version(),key()));var before=draftState();var body=saveBody("越权不得保存");
        for(var actor:List.of(applicant,reviewer,account("ADMIN")))assertEquals(404,actor.send("PUT","/me/teams/"+team+"/recruitment-draft",body,true,key()).statusCode());
        assertEquals(before,draftState());
    }
    @Test void multiMemberSameKeySaveReplaysWithoutDuplicateEvents()throws Exception {
        join();data(begin(version(),key()));var body=saveBody("多人幂等保存");String k=key();
        int events=count("SELECT COUNT(*) FROM team_draft_events WHERE team_id=?",team),notices=count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope);
        var first=data(saveInput(body,k));assertEquals(first,data(saveInput(body,k)));
        assertEquals(events+1,count("SELECT COUNT(*) FROM team_draft_events WHERE team_id=?",team));
        assertEquals(notices+1,count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope));
        assertEquals(409,saveInput(saveBody("同键改内容"),k).statusCode());
    }
    @Test void multiMemberNotificationFailureRollsBackSaveAndReplaysAfterRecovery()throws Exception {
        join();data(begin(version(),key()));var before=draftState();var members=memberState();var body=saveBody("通知回滚验证");String k=key();long v=version();
        NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled multi save failure")).doCallRealMethod().when(target).publishTeamDraft(captain.user,scope,revision,team,v+1);
        assertEquals(500,saveInput(body,k).statusCode());assertEquals(before,draftState());assertEquals(members,memberState());
        data(saveInput(body,k));assertEquals(members,memberState());
    }
    @Test void savingSmallerPrivateDraftRacesOldApprovedJoinWithoutLosingMembers()throws Exception {
        join();data(begin(version(),key()));var other=account();skill(other);long request=data(apply(other,team)).get("id").asLong();
        var body=resized("缩小私有工作稿",2,1,1);var result=race(()->saveInput(body,key()).statusCode(),()->captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","按旧版入队","eligibilityAcknowledged",true),true,key()).statusCode());
        assertTrue(result.get(0)==200 || result.get(0)==409,result.toString());assertEquals(200,result.get(1));
        assertEquals(3,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
        if(result.get(0)==200)assertEquals(409,captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",version(),"eligibilityAcknowledged",true),true,key()).statusCode());
        data(saveInput(resized("按最新成员修复工作稿",3,1,2),key()));
        assertEquals(3,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void multiMemberSaveRacingExitHasOneVersionWinner()throws Exception {
        long member=join();data(begin(version(),key()));long v=version();var body=saveBody("退出并发保存");
        var result=race(()->saveInput(body,key()).statusCode(),()->applicant.send("POST","/me/team-memberships/"+member+"/leave",Map.of("expectedTeamVersion",v,"reasonCode","SCHEDULE_CHANGED"),true,key()).statusCode());
        assertEquals(List.of(200,409),result.stream().sorted().toList());assertEquals(v+1,version());
        assertEquals(1,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=? AND user_id=?",team,captain.user));
    }
    JsonNode position(JsonNode draft,String code){for(var item:draft.get("positions"))if(code.equals(item.get("code").asText()))return item;throw new AssertionError("Missing position "+code);}
    void occupancy(JsonNode draft,int dev,int design){
        assertEquals(dev,position(draft,"DEV").get("memberCount").asInt());assertEquals(design,position(draft,"DESIGN").get("memberCount").asInt());
        assertEquals(dev+design,draft.get("team").get("memberCount").asInt());
    }
    @Test void draftOccupancyIncludesCaptainWithoutExposingMemberIdentities()throws Exception {
        var d=draftState();occupancy(d,1,0);Set<String> fields=new HashSet<>();position(d,"DEV").properties().forEach(e->fields.add(e.getKey()));
        assertEquals(Set.of("id","code","title","targetCount","memberCount","requirementsText","skills"),fields);
        assertFalse(published().get("positions").get(0).has("memberCount"));
    }
    @Test void pendingApplicationsAndInvitationsDoNotOccupyDraftPositions()throws Exception {
        data(apply(applicant,team));var other=account();skill(other);invite(other);occupancy(draftState(),1,0);
        assertEquals(2,count("SELECT COUNT(*) FROM pending_team_requests WHERE team_id=?",team));
    }
    @Test void leavingReleasesDraftPositionWhileMembershipHistoryRemains()throws Exception {
        long member=join();occupancy(draftState(),1,1);
        data(applicant.send("POST","/me/team-memberships/"+member+"/leave",Map.of("expectedTeamVersion",version(),"reasonCode","SCHEDULE_CHANGED"),true,key()));
        occupancy(draftState(),1,0);assertEquals(2,count("SELECT COUNT(*) FROM team_memberships WHERE team_id=?",team));
    }
    @Test void removingMemberReleasesOnlyThatPositionOccupancy()throws Exception {
        long member=join();
        data(captain.send("POST","/me/teams/"+team+"/memberships/"+member+"/remove",Map.of("expectedTeamVersion",version(),"reason","合成移除后统计"),true,key()));
        occupancy(draftState(),1,0);assertEquals(1,count("SELECT COUNT(*) FROM team_memberships WHERE team_id=? AND end_action='REMOVED'",team));
    }
    @Test void oldApprovedJoinCanMakePrivateTargetSmallerThanActualOccupancyWithoutClamping()throws Exception {
        join();data(begin(version(),key()));data(saveInput(resized("合成私有缩容",2,1,1),key()));
        var other=account();skill(other);long request=data(apply(other,team)).get("id").asLong();
        data(captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成旧版席位","eligibilityAcknowledged",true),true,key()));
        var d=draftState();occupancy(d,1,2);assertEquals(1,position(d,"DESIGN").get("targetCount").asInt());
        assertEquals(409,captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",version(),"eligibilityAcknowledged",true),true,key()).statusCode());
    }
    @Test void completionReportsZeroOccupancyAndKeepsAllPositionHistory()throws Exception {
        fullTeam();data(captain.send("POST","/me/teams/"+team+"/complete",Map.of("expectedVersion",version(),"reason","合成结束统计","confirmed",true),true,key()));
        occupancy(draftState(),0,0);assertEquals(3,count("SELECT COUNT(*) FROM team_memberships WHERE team_id=?",team));
    }
    @Test void transferredCaptainReadsSameOccupancyWhileOldCaptainLosesPrivateDraftAccess()throws Exception {
        long member=join();long intent=transfer(member);long currentVersion=version();
        data(applicant.send("POST","/me/captain-transfers/"+intent+"/accept",Map.of("expectedVersion",1,"expectedTeamVersion",currentVersion,"reason","合成接任统计","confirmed",true),true,key()));
        occupancy(data(applicant.send("GET","/me/teams/"+team+"/recruitment-draft",null,false,null)),1,1);
        assertEquals(404,captain.send("GET","/me/teams/"+team+"/recruitment-draft",null,false,null).statusCode());
    }
    @Test void draftOccupancyReadHasNoBusinessSideEffectsAndDoesNotAcceptForgedCounts()throws Exception {
        join();data(begin(version(),key()));var members=memberState();long v=version();
        int notices=count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope),events=count("SELECT COUNT(*) FROM team_draft_events WHERE team_id=?",team),receipts=count("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=?",captain.user);
        occupancy(draftState(),1,1);occupancy(draftState(),1,1);
        assertEquals(v,version());assertEquals(members,memberState());assertEquals(notices,count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope));
        assertEquals(events,count("SELECT COUNT(*) FROM team_draft_events WHERE team_id=?",team));assertEquals(receipts,count("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=?",captain.user));
        var forged=resized("不能伪造只读占用",3,1,2);((tools.jackson.databind.node.ObjectNode)forged.get("positions").get(0)).put("memberCount",0);
        assertEquals(400,saveInput(forged,key()).statusCode());assertEquals(v,version());
    }
    @Test void draftOccupancyIsPrivateForGuestMemberModeratorAndAdmin()throws Exception {
        join();var guest=new Client();var admin=account("ADMIN");
        assertEquals(401,guest.send("GET","/me/teams/"+team+"/recruitment-draft",null,false,null).statusCode());
        for(var reader:List.of(applicant,reviewer,admin)){var r=reader.send("GET","/me/teams/"+team+"/recruitment-draft",null,false,null);assertEquals(404,r.statusCode());assertFalse(json.readTree(r.body()).has("positions"));}
    }
    @Test void draftTotalAndPositionOccupancyShareSnapshotAcrossConcurrentJoin()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();var reached=new CountDownLatch(1);var resume=new CountDownLatch(1);var armed=new AtomicBoolean(true);
        TeamService target=AopTestUtils.getUltimateTargetObject(teamService);var pool=Executors.newSingleThreadExecutor();
        doAnswer(invocation->{Object value=invocation.callRealMethod();if(armed.compareAndSet(true,false)){reached.countDown();if(!resume.await(20,TimeUnit.SECONDS))throw new IllegalStateException("Snapshot test barrier timeout");}return value;}).when(target).detail(captain.user,team);
        try {
            var reading=pool.submit(()->draftState());assertTrue(reached.await(10,TimeUnit.SECONDS));
            data(captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","快照之间真实入队","eligibilityAcknowledged",true),true,key()));
            resume.countDown();var before=reading.get(20,TimeUnit.SECONDS);occupancy(before,1,0);assertEquals(4,before.get("team").get("version").asLong());
            occupancy(draftState(),1,1);
        } finally {resume.countDown();pool.shutdownNow();doCallRealMethod().when(target).detail(captain.user,team);}
    }
    JsonNode migrationPreview()throws Exception{return data(captain.send("GET","/me/teams/"+team+"/source-migration-preview",null,false,null));}
    long nextSource(){
        long next=insert("INSERT INTO competition_revisions(scope_id,revision_no,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,2,?,'合成新版来源，不代表官方核验','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,captain.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",next,next,scope);return next;
    }
    @Test void migrationPreviewDistinguishesUnchangedSourceWithoutChangingTeam()throws Exception {
        var before=draftState();var p=migrationPreview();assertFalse(p.get("automaticChecksPassed").asBoolean());assertTrue(p.get("blockers").toString().contains("SOURCE_UNCHANGED"));assertEquals(before,draftState());
    }
    @Test void migrationPreviewShowsNewPublicSourceWithoutMigratingOrWritingNotifications()throws Exception {
        join();var members=memberState();long v=version();int notices=count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope);long next=nextSource();
        var p=migrationPreview();assertTrue(p.get("automaticChecksPassed").asBoolean());assertEquals(Long.toString(next),p.get("latestPublicSource").get("revisionId").asText());assertEquals(Long.toString(revision),p.get("boundRevisionId").asText());
        assertEquals(2,p.get("memberCount").asInt());assertEquals(v,version());assertEquals(members,memberState());assertEquals(notices,count("SELECT COUNT(*) FROM notifications WHERE scope_id=?",scope));
        assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());
    }
    @Test void migrationPreviewRequiresWithdrawalOfOldPendingReview()throws Exception {
        data(begin(version(),key()));submit();nextSource();var p=migrationPreview();assertFalse(p.get("automaticChecksPassed").asBoolean());assertTrue(p.get("blockers").toString().contains("PENDING_RECRUITMENT_REVIEW"));assertEquals(1,count("SELECT COUNT(*) FROM team_recruitment_submissions WHERE team_id=? AND state='PENDING'",team));
    }
    @Test void migrationPreviewBlocksNewLimitBelowActualMembersWithoutKickingAnyone()throws Exception {
        fullTeam();var members=memberState();long next=nextSource();db.update("UPDATE competition_revisions SET max_members=2 WHERE id=?",next);
        assertTrue(migrationPreview().get("blockers").toString().contains("MEMBERS_EXCEED_LIMIT"));assertEquals(members,memberState());assertEquals(3,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
    }
    @Test void migrationPreviewReportsIndividualDeadlineSuspensionAndEndedConflicts()throws Exception {
        long next=nextSource();db.update("UPDATE competition_revisions SET entry_mode='INDIVIDUAL',min_members=1,max_members=1 WHERE id=?",next);assertTrue(migrationPreview().get("blockers").toString().contains("ENTRY_MODE_NOT_TEAM"));
        db.update("UPDATE competition_revisions SET entry_mode='TEAM',min_members=2,max_members=5,registration_closes_at=? WHERE id=?",Timestamp.from(NOW),next);assertTrue(migrationPreview().get("blockers").toString().contains("REGISTRATION_CLOSED"));
        db.update("UPDATE competition_revisions SET registration_closes_at=?,registration_suspension='SUSPENDED' WHERE id=?",Timestamp.from(NOW.plusSeconds(3600)),next);assertTrue(migrationPreview().get("blockers").toString().contains("REGISTRATION_SUSPENDED"));
        db.update("UPDATE competition_revisions SET event_progress='ENDED' WHERE id=?",next);assertTrue(migrationPreview().get("blockers").toString().contains("EVENT_UNAVAILABLE"));
    }
    @Test void migrationPreviewDoesNotLeakPrivateOrArchivedSource()throws Exception {
        nextSource();for(String state:List.of("SUSPENDED","ARCHIVED")){db.update("UPDATE competition_scopes SET publication_status=? WHERE id=?",state,scope);var p=migrationPreview();assertTrue(p.get("latestPublicSource").isNull());assertTrue(p.get("blockers").toString().contains("SOURCE_NOT_PUBLIC"));}
    }
    @Test void migrationPreviewPreservesCaptainOnlyAuthorizationAndStrictParameters()throws Exception {
        var admin=account("ADMIN");for(var reader:List.of(applicant,reviewer,admin))assertEquals(404,reader.send("GET","/me/teams/"+team+"/source-migration-preview",null,false,null).statusCode());
        assertEquals(401,new Client().send("GET","/me/teams/"+team+"/source-migration-preview",null,false,null).statusCode());
        for(String suffix:List.of("?actor=1","?role=ADMIN","?expectedVersion=1","?x=1&x=2"))assertEquals(400,captain.send("GET","/me/teams/"+team+"/source-migration-preview"+suffix,null,false,null).statusCode());
    }
    @Test void migrationPreviewSeparatesRepairableDraftAdjustmentsFromMemberConflicts()throws Exception {
        long next=nextSource();db.update("UPDATE competition_revisions SET max_members=2,registration_closes_at=? WHERE id=?",Timestamp.from(NOW.plusSeconds(900)),next);
        var p=migrationPreview();assertTrue(p.get("automaticChecksPassed").asBoolean());assertTrue(p.get("draftAdjustments").toString().contains("CAPACITY_ADJUSTMENT_REQUIRED"));assertTrue(p.get("draftAdjustments").toString().contains("DEADLINE_ADJUSTMENT_REQUIRED"));
    }
    @Test void migrationPreviewDoesNotReopenClosedTeamsAndBlocksEndedTeams()throws Exception {
        data(captain.send("POST","/me/teams/"+team+"/close-recruitment",Map.of("expectedVersion",version(),"reason","合成关闭"),true,key()));nextSource();assertTrue(migrationPreview().get("automaticChecksPassed").asBoolean());assertEquals("CLOSED",draftState().get("team").get("recruitmentStatus").asText());
        data(captain.send("POST","/me/teams/"+team+"/complete",Map.of("expectedVersion",version(),"reason","合成结束","confirmed",true),true,key()));assertTrue(migrationPreview().get("blockers").toString().contains("TEAM_INACTIVE"));
    }
    long design(){return db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DESIGN'",Long.class,team);}
    tools.jackson.databind.node.ObjectNode omitDesign(boolean explicit)throws Exception {
        var body=(tools.jackson.databind.node.ObjectNode)json.valueToTree(saveBody("合成空岗停用工作稿"));
        var only=json.createArrayNode();for(var p:body.get("positions"))if(p.get("code").asText().equals("DEV")){var copy=(tools.jackson.databind.node.ObjectNode)p.deepCopy();copy.put("targetCount",3);only.add(copy);}
        body.set("positions",only);if(explicit)body.set("omittedPositionCodes",json.valueToTree(List.of("DESIGN")));return body;
    }
    tools.jackson.databind.node.ObjectNode restoreDesign(JsonNode position)throws Exception {
        var body=(tools.jackson.databind.node.ObjectNode)json.valueToTree(saveBody("合成恢复原逻辑岗位"));
        for(var p:body.get("positions"))((tools.jackson.databind.node.ObjectNode)p).put("targetCount",1);
        var restored=(tools.jackson.databind.node.ObjectNode)position.deepCopy();restored.remove("id");restored.remove("memberCount");restored.put("targetCount",2);
        ((tools.jackson.databind.node.ArrayNode)body.get("positions")).add(restored);return body;
    }
    JsonNode omittedDesign()throws Exception {var rows=draftState().get("omittedPositions");assertEquals(1,rows.size());assertEquals("DESIGN",rows.get(0).get("code").asText());return rows.get(0);}
    void assertNotRetired(long position){assertNull(db.queryForObject("SELECT retired_at FROM team_positions WHERE id=?",Timestamp.class,position));}
    @Test void positionOmissionPreservesPublicSnapshotSkillsAndStableId()throws Exception {
        long position=design();var before=published();var skills=db.queryForList("SELECT * FROM team_position_skills WHERE position_id=?",position);
        data(begin(version(),key()));data(saveInput(omitDesign(true),key()));
        assertEquals(before,published());assertNotRetired(position);assertEquals(Long.toString(position),omittedDesign().get("id").asText());assertEquals(0,omittedDesign().get("memberCount").asInt());
        assertEquals(1,draftState().get("positions").size());assertEquals(skills,db.queryForList("SELECT * FROM team_position_skills WHERE position_id=?",position));
        assertEquals(1,count("SELECT COUNT(*) FROM team_position_events WHERE position_id=? AND action='DRAFT_OMITTED'",position));
    }
    @Test void positionRetirementHappensOnlyWithApprovedReplacement()throws Exception {
        long position=design(),old=db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team);
        data(begin(version(),key()));data(saveInput(omitDesign(true),key()));long pending=submit();assertNotRetired(position);
        assertEquals(0,count("SELECT COUNT(*) FROM team_submission_positions WHERE submission_id=? AND position_id=?",pending,position));
        assertEquals(1,count("SELECT COUNT(*) FROM team_submission_positions WHERE submission_id=? AND position_id=?",old,position));
        claim(pending);approve(pending);assertNotNull(db.queryForObject("SELECT retired_at FROM team_positions WHERE id=?",Timestamp.class,position));
        assertEquals(0,draftState().get("omittedPositions").size());assertEquals(1,published().get("positions").size());
        assertEquals(1,count("SELECT COUNT(*) FROM team_position_events WHERE position_id=? AND action='RETIRED' AND submission_id=?",position,pending));
        assertEquals(1,count("SELECT COUNT(*) FROM team_submission_skills WHERE submission_id=? AND position_id=?",old,position));
    }
    @Test void positionWithHistoricalMemberCanRetireWhenNoEffectiveMemberRemains()throws Exception {
        long member=join(),position=design();data(applicant.send("POST","/me/team-memberships/"+member+"/leave",Map.of("expectedTeamVersion",version(),"reasonCode","SCHEDULE_CHANGED"),true,key()));var history=memberState();
        data(begin(version(),key()));data(saveInput(omitDesign(true),key()));long pending=submit();claim(pending);approve(pending);
        assertEquals(history,memberState());assertNotNull(db.queryForObject("SELECT retired_at FROM team_positions WHERE id=?",Timestamp.class,position));
        assertEquals(1,count("SELECT COUNT(*) FROM team_memberships WHERE id=? AND position_id=? AND left_at IS NOT NULL",member,position));
    }
    @Test void positionWithEffectiveMemberCannotBeOmittedEvenExplicitly()throws Exception {
        join();data(begin(version(),key()));var before=draftState();var members=memberState();
        assertEquals(409,saveInput(omitDesign(true),key()).statusCode());assertEquals(before,draftState());assertEquals(members,memberState());
        assertEquals(0,count("SELECT COUNT(*) FROM team_position_events WHERE team_id=?",team));
    }
    @Test void positionOmissionCanBeRestoredUnderOriginalCodeAndIdBeforeApproval()throws Exception {
        long position=design();data(begin(version(),key()));data(saveInput(omitDesign(true),key()));var omitted=omittedDesign();
        data(saveInput(restoreDesign(omitted),key()));assertEquals(0,draftState().get("omittedPositions").size());assertEquals(2,draftState().get("positions").size());assertEquals(position,design());assertNotRetired(position);
        assertEquals(1,count("SELECT COUNT(*) FROM team_position_events WHERE position_id=? AND action='DRAFT_RESTORED'",position));
    }
    @Test void positionOldApplicationMayJoinThenBlocksSubmissionUntilRestored()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong(),position=design();data(begin(version(),key()));data(saveInput(omitDesign(true),key()));
        data(captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","按旧公开快照入队","eligibilityAcknowledged",true),true,key()));
        assertEquals(1,omittedDesign().get("memberCount").asInt());assertNotRetired(position);
        assertEquals(409,captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",version(),"eligibilityAcknowledged",true),true,key()).statusCode());
        var members=memberState();data(saveInput(restoreDesign(omittedDesign()),key()));long pending=submit();claim(pending);approve(pending);assertEquals(members,memberState());
    }
    @Test void positionOldInvitationCanJoinWithoutEnteringARetiredLogicalPosition()throws Exception {
        long invitation=invite(applicant),position=design();data(begin(version(),key()));data(saveInput(omitDesign(true),key()));
        data(applicant.send("POST","/me/team-invitations/"+invitation+"/accept",Map.of("expectedVersion",1,"expectedRecruitmentVersion",3,"reason","旧邀请由本人接受","confirmed",true,"eligibilityAcknowledged",true),true,key()));
        assertEquals(1,omittedDesign().get("memberCount").asInt());assertNotRetired(position);
        assertEquals(409,captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",version(),"eligibilityAcknowledged",true),true,key()).statusCode());
    }
    @Test void positionOldPendingRequestsStayBoundAndCannotJoinAfterNewReview()throws Exception {
        long application=data(apply(applicant,team)).get("id").asLong();var invited=account();skill(invited);long invitation=invite(invited);
        long bound=db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team);data(begin(version(),key()));data(saveInput(omitDesign(true),key()));long pending=submit();claim(pending);approve(pending);
        assertEquals(2,count("SELECT COUNT(*) FROM team_requests WHERE team_id=? AND state='PENDING' AND submission_id=?",team,bound));
        assertEquals(409,captain.send("POST","/me/teams/"+team+"/applications/"+application+"/approve",Map.of("expectedVersion",1,"reason","旧申请不换绑","eligibilityAcknowledged",true),true,key()).statusCode());
        assertEquals(409,invited.send("POST","/me/team-invitations/"+invitation+"/accept",Map.of("expectedVersion",1,"expectedRecruitmentVersion",3,"reason","旧邀请不换绑","confirmed",true,"eligibilityAcknowledged",true),true,key()).statusCode());
        data(applicant.send("POST","/me/team-applications/"+application+"/withdraw",Map.of("expectedVersion",1,"reason","本人撤回旧申请"),true,key()));
        data(invited.send("POST","/me/team-invitations/"+invitation+"/reject",Map.of("expectedVersion",1,"reason","本人拒绝旧邀请"),true,key()));
    }
    @Test void positionWithdrawnReviewDoesNotFinalizeAndCanRestore()throws Exception {
        long position=design();data(begin(version(),key()));data(saveInput(omitDesign(true),key()));long pending=submit();
        data(captain.send("POST","/me/teams/"+team+"/recruitment-submissions/"+pending+"/withdraw",Map.of("expectedVersion",version(),"reason","合成撤回"),true,key()));
        assertNotRetired(position);data(saveInput(restoreDesign(omittedDesign()),key()));assertEquals(position,design());
    }
    @Test void positionRejectedReviewDoesNotFinalizeAndCanRestore()throws Exception {
        long position=design();data(begin(version(),key()));data(saveInput(omitDesign(true),key()));long pending=submit();claim(pending);
        data(reviewer.send("POST","/admin/team-recruitment-submissions/"+pending+"/reject",Map.of("expectedVersion",2,"reason","合成驳回，未正式退役"),true,key()));
        assertNotRetired(position);data(saveInput(restoreDesign(omittedDesign()),key()));assertEquals(position,design());
    }
    @Test void positionRetiredCodeCannotBeReusedButNewCodeGetsNewStableId()throws Exception {
        long position=design();data(begin(version(),key()));data(saveInput(omitDesign(true),key()));var removed=omittedDesign();long pending=submit();claim(pending);approve(pending);data(begin(version(),key()));
        var restored=restoreDesign(removed);assertEquals(400,saveInput(restored,key()).statusCode());
        for(var p:restored.get("positions"))if(p.get("code").asText().equals("DESIGN"))((tools.jackson.databind.node.ObjectNode)p).put("code","DESIGN_NEW");
        data(saveInput(restored,key()));assertNotEquals(position,db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DESIGN_NEW'",Long.class,team));
        assertEquals(position,design());
    }
    @Test void positionOmissionSameKeyReplayHasOneEventAndOneNotification()throws Exception {
        data(begin(version(),key()));var input=omitDesign(true);String k=key();long v=version();
        assertEquals(List.of(200,200),race(()->saveInput(input,k).statusCode(),()->saveInput(input,k).statusCode()));
        data(saveInput(input,k));assertEquals(v+1,version());assertEquals(1,count("SELECT COUNT(*) FROM team_position_events WHERE team_id=? AND action='DRAFT_OMITTED'",team));
        assertEquals(1,count("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind='TEAM_DRAFT_SAVED' AND event_key=?",scope,"team-draft:"+team+":"+(v+1)));
        input.put("captainPositionCode","OTHER");assertEquals(409,saveInput(input,k).statusCode());
    }
    @Test void positionSaveNoticeFailureRollsBackOmissionAndAuditThenSameKeyRetries()throws Exception {
        data(begin(version(),key()));long v=version();var before=draftState();var input=omitDesign(true);String k=key();
        NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled omission notice failure")).doCallRealMethod().when(target).publishTeamDraft(captain.user,scope,revision,team,v+1);
        assertEquals(500,saveInput(input,k).statusCode());assertEquals(before,draftState());assertEquals(0,count("SELECT COUNT(*) FROM team_position_events WHERE team_id=?",team));
        data(saveInput(input,k));assertEquals(1,count("SELECT COUNT(*) FROM team_position_events WHERE team_id=?",team));
    }
    @Test void positionApprovalNoticeFailureRollsBackRetirementPointerAuditAndReceipt()throws Exception {
        data(begin(version(),key()));data(saveInput(omitDesign(true),key()));long position=design(),pending=submit();claim(pending);long v=version();String k=key();
        NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled retirement notice failure")).doCallRealMethod().when(target).publishRecruitmentApproval(captain.user,scope,revision,team,pending);
        var body=Map.of("expectedVersion",2,"reason","合成批准退役","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true));String path="/admin/team-recruitment-submissions/"+pending+"/approve";
        assertEquals(500,reviewer.send("POST",path,body,true,k).statusCode());assertNotRetired(position);assertEquals(v,version());assertNull(db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,team));
        assertEquals("PENDING",db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,pending));assertEquals(0,count("SELECT COUNT(*) FROM team_position_events WHERE position_id=? AND action='RETIRED'",position));
        data(reviewer.send("POST",path,body,true,k));data(reviewer.send("POST",path,body,true,k));assertEquals(1,count("SELECT COUNT(*) FROM team_position_events WHERE position_id=? AND action='RETIRED'",position));
    }
    @Test void positionOmissionAndOldJoinRaceNeverRetiresAnOccupiedPosition()throws Exception {
        long request=data(apply(applicant,team)).get("id").asLong();data(begin(version(),key()));var input=omitDesign(true);
        var outcomes=race(()->saveInput(input,key()).statusCode(),()->captain.send("POST","/me/teams/"+team+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","并发旧招募入队","eligibilityAcknowledged",true),true,key()).statusCode());
        assertTrue(outcomes.get(0)==200 || outcomes.get(0)==409);assertEquals(200,outcomes.get(1));assertNotRetired(design());assertEquals(2,count("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",team));
        if(outcomes.get(0)==200)assertEquals(1,omittedDesign().get("memberCount").asInt());
    }
    @Test void positionOmissionAndSubmissionRaceHaveOneVersionWinner()throws Exception {
        data(begin(version(),key()));var input=omitDesign(true);long v=version();
        assertEquals(List.of(200,409),race(()->saveInput(input,key()).statusCode(),()->captain.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",v,"eligibilityAcknowledged",true),true,key()).statusCode()).stream().sorted().toList());
        assertEquals(v+1,version());assertNotRetired(design());
    }
    @Test void positionIntentRejectsForeignDuplicateRetiredOrStillIncludedCodesAndSpoofing()throws Exception {
        data(begin(version(),key()));long v=version();
        for(var codes:List.of(List.of("OTHER"),List.of("DEV"),List.of("DESIGN","DESIGN"))) {var input=omitDesign(true);input.set("omittedPositionCodes",json.valueToTree(codes));assertEquals(400,saveInput(input,key()).statusCode());}
        var input=omitDesign(true);input.put("actor",captain.user);assertEquals(400,saveInput(input,key()).statusCode());input=omitDesign(true);input.put("omittedPositionCodes","DESIGN");assertEquals(400,saveInput(input,key()).statusCode());
        assertEquals(403,captain.send("PUT","/me/teams/"+team+"/recruitment-draft",omitDesign(true),false,key()).statusCode());
        for(var other:List.of(applicant,reviewer,account("ADMIN")))assertEquals(404,other.send("PUT","/me/teams/"+team+"/recruitment-draft",omitDesign(true),true,key()).statusCode());
        assertEquals(v,version());assertEquals(0,count("SELECT COUNT(*) FROM team_position_events WHERE team_id=?",team));
    }
    @Test void positionOmittedDetailsRemainPrivateForMembersAndAdministrators()throws Exception {
        data(begin(version(),key()));data(saveInput(omitDesign(true),key()));
        for(var other:List.of(applicant,reviewer,account("ADMIN"))) {var r=other.send("GET","/me/teams/"+team+"/recruitment-draft",null,false,null);assertEquals(404,r.statusCode());assertFalse(r.body().contains("omittedPositions"));}
        assertEquals(401,new Client().send("GET","/me/teams/"+team+"/recruitment-draft",null,false,null).statusCode());
    }
    @Test void positionLegacySaveReceiptHashDoesNotGainAnEmptyOptionalField()throws Exception {
        data(begin(version(),key()));var input=saveBody("合成兼容旧请求回执");String k=key();var receipt=data(saveInput(input,k));
        var dto=json.readValue(json.writeValueAsString(input),com.competitionpartner.modules.team.dto.RecruitmentDtos.Save.class);
        var legacy=(tools.jackson.databind.node.ObjectNode)json.valueToTree(dto);legacy.remove("omittedPositionCodes");
        String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(legacy).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        db.update("UPDATE business_idempotency SET request_hash=? WHERE actor_user_id=? AND operation='TEAM_DRAFT_SAVE' AND target_id=? AND idempotency_key=?",hash,captain.user,team,k);
        assertEquals(receipt,data(saveInput(input,k)));assertFalse(json.writeValueAsString(dto).contains("omittedPositionCodes"));
    }
    @Test void positionClosedRecruitmentDoesNotReopenWhenRetirementIsApproved()throws Exception {
        data(captain.send("POST","/me/teams/"+team+"/close-recruitment",Map.of("expectedVersion",version(),"reason","合成关闭"),true,key()));
        data(begin(version(),key()));data(saveInput(omitDesign(true),key()));long pending=submit();claim(pending);approve(pending);
        assertNotNull(db.queryForObject("SELECT retired_at FROM team_positions WHERE id=?",Timestamp.class,design()));assertEquals(404,captain.send("GET","/teams/"+team,null,false,null).statusCode());assertEquals("CLOSED",draftState().get("team").get("recruitmentStatus").asText());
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
            db.update("DELETE FROM team_position_events WHERE team_id IN ("+t+")");
            db.update("DELETE e FROM captain_transfer_events e JOIN captain_transfers r ON r.id=e.transfer_id WHERE r.scope_id=?",scope);db.update("DELETE FROM captain_transfers WHERE scope_id=?",scope);
            db.update("DELETE e FROM team_request_events e JOIN team_requests r ON r.id=e.request_id WHERE r.scope_id=?",scope);db.update("DELETE p FROM pending_team_requests p JOIN team_requests r ON r.id=p.request_id WHERE r.scope_id=?",scope);db.update("DELETE FROM team_requests WHERE scope_id=?",scope);
            db.update("UPDATE teams SET recruitment_edit_base_id=NULL,approved_submission_id=NULL WHERE scope_id=?",scope);db.update("DELETE FROM notifications WHERE scope_id=?",scope);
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
