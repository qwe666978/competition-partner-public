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

/** Real HTTP/MySQL; approved competition fixtures are explicitly not human verification. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000", "app.auth-rate-limit.logins-per-minute=1000", "app.teams.actions-per-minute=1000", "app.team-discovery.requests-per-minute=1000"})
class RecruitmentReviewApiIT {
    static final Instant NOW = Instant.parse("2026-11-12T06:00:00Z");
    static final String PASSWORD = "Isolated-review-test-passphrase-42";
    static final String ROOT = "/admin/team-recruitment-submissions";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired com.competitionpartner.modules.team.service.RecruitmentReviewService reviewService;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notifications;
    final ObjectMapper json = new ObjectMapper();
    final List<Long> users = new ArrayList<>();
    long series, event, scope, revision;
    record Submitted(Client owner, long team, long id) {}
    record Source(long series,long event,long scope,long revision) {}
    final List<Source> extraSources=new ArrayList<>();

    @Test void claimUnlocksOnlyTheStoredSnapshotAndDoesNotPublishOrChangeTeamVersion() throws Exception {
        var s = submitted(); var reviewer = account("MODERATOR");
        assertEquals(404, reviewer.send("GET", ROOT+"/"+s.id, null, false, null).statusCode());
        var item = find(reviewer,s.id); assertFalse(item.get("claimed").asBoolean());
        assertFalse(item.has("submittedBy")); assertFalse(item.has("goal"));
        var result = claim(reviewer,s.id,1,key()); assertEquals(2,result.get("reviewVersion").asInt());
        var detail = data(reviewer.send("GET",ROOT+"/"+s.id,null,false,null));
        assertEquals("测试目标（非真实招募）",detail.get("snapshot").get("goal").asText());
        assertEquals("Java",detail.get("snapshot").get("positions").get(0).get("skills").get(0).get("name").asText());
        assertFalse(detail.toString().contains("submittedBy")); assertFalse(detail.toString().contains("claimedBy"));
        assertEquals(3, data(s.owner.send("GET","/me/teams/"+s.team,null,false,null)).get("version").asInt());
        assertEquals("PENDING",state(s.id)); assertEquals("PUBLISHED",db.queryForObject("SELECT publication_status FROM competition_scopes WHERE id=?",String.class,scope));
    }
    @Test void realSessionRolesAndObjectAuthorizationApplyIncludingAdminSelfReview() throws Exception {
        var s = submitted("ADMIN"); var user = account(); var admin = account("ADMIN");
        assertEquals(401,new Client().send("GET",ROOT,null,false,null).statusCode());
        assertEquals(403,user.send("GET",ROOT,null,false,null).statusCode());
        assertEquals(403,user.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,key()).statusCode());
        assertNull(find(s.owner,s.id));
        assertEquals(404,s.owner.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,key()).statusCode());
        assertEquals(404,s.owner.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());
        claim(admin,s.id,1,key());
        assertEquals(200,admin.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());
        assertEquals(404,admin.send("GET","/me/teams/"+s.team+"/recruitment-submissions/"+s.id,null,false,null).statusCode());
    }
    @Test void pastMembersAndStoredSubmitterCannotClaimEvenWithStaffRole() throws Exception {
        var s = submitted(); var past = account("MODERATOR"); var submitter = account("ADMIN");
        db.update("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at,left_at,end_reason,end_action) VALUES(?,?,?,'CAPTAIN',?,?,?,'ENDED')",
            s.team,scope,past.user,Timestamp.from(NOW),Timestamp.from(NOW),"测试历史成员，不是实际转让");
        assertNull(find(past,s.id)); assertEquals(404,past.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,key()).statusCode());
        db.update("UPDATE team_recruitment_submissions SET submitted_by=? WHERE id=?",submitter.user,s.id);
        assertNull(find(submitter,s.id)); assertEquals(404,submitter.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,key()).statusCode());
    }
    @Test void strictQueryBodyAndIdentifierContractsRejectClientIdentity() throws Exception {
        var s=submitted();var r=account("MODERATOR");
        for(String query:List.of("?page=0","?size=51","?page=1&page=2","?actorId=1","?size=","?page=","?size"))
            assertEquals(400,r.send("GET",ROOT+query,null,false,null).statusCode(),query);
        assertEquals(400,r.send("GET",ROOT+"/0",null,false,null).statusCode());
        assertEquals(400,r.send("GET",ROOT+"/"+s.id+"?size=1",null,false,null).statusCode());
        for(Object body:List.of(Map.of(),Map.of("expectedVersion",0),Map.of("expectedVersion",1,"actorId",r.user),Map.of("expectedVersion",1,"role","ADMIN")))
            assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/claim",body,true,key()).statusCode());
        assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/claim?page=1",Map.of("expectedVersion",1),true,key()).statusCode());
    }
    @Test void csrfAndValidIdempotencyKeyAreRequired() throws Exception {
        var s=submitted();var r=account("MODERATOR");
        assertEquals(403,r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),false,key()).statusCode());
        for(String k:List.of("short","invalid.key.with.symbol"))
            assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,k).statusCode());
        assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,null).statusCode());
        assertEquals(1,version(s.id));
    }
    @Test void replayDoesNotDuplicateAuditOrNotificationAndChangedBodyConflicts() throws Exception {
        var s=submitted();var r=account("MODERATOR");String k=key();var first=claim(r,s.id,1,k);
        assertEquals(first,claim(r,s.id,1,k));
        assertEquals(409,r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",2),true,k).statusCode());
        assertEquals(409,r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,key()).statusCode());
        claim(r,s.id,2,key());
        assertEquals(1,audits(s.id));assertEquals(1,notices(r.user,s.id));assertTrue(find(r,s.id).get("claimed").asBoolean());
    }
    @Test void anotherReviewerCannotClaimOrReadAnAssignedTask() throws Exception {
        var s=submitted();var a=account("MODERATOR");var b=account("ADMIN");claim(a,s.id,1,key());
        assertNull(find(b,s.id));assertEquals(404,b.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());
        assertEquals(409,b.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",2),true,key()).statusCode());
        assertEquals(a.user,db.queryForObject("SELECT claimed_by FROM team_recruitment_submissions WHERE id=?",Long.class,s.id));
    }
    @Test void twoConcurrentReviewersHaveExactlyOneWinner() throws Exception {
        var s=submitted();var a=account("MODERATOR");var b=account("MODERATOR");
        var results=race(()->a.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,key()).statusCode(),
            ()->b.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,key()).statusCode());
        assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(1,audits(s.id));
        assertEquals(1,notices(a.user,s.id)+notices(b.user,s.id));assertEquals(2,version(s.id));
    }
    @Test void withdrawalClosesAccessButHistoricalClaimReplayCannotReopenIt() throws Exception {
        var s=submitted();var r=account("MODERATOR");String k=key();claim(r,s.id,1,k);withdraw(s);
        assertEquals("WITHDRAWN",state(s.id));assertNull(find(r,s.id));
        assertEquals(404,r.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());claim(r,s.id,1,k);
        assertEquals(409,r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",2),true,key()).statusCode());
        assertEquals("WITHDRAWN",state(s.id));assertEquals(1,audits(s.id));
    }
    @Test void dissolutionCancelsClaimedTaskWithoutDeletingAssignmentHistory() throws Exception {
        var s=submitted();var r=account("MODERATOR");String k=key();claim(r,s.id,1,k);dissolve(s);
        assertEquals("CANCELLED",state(s.id));assertNull(find(r,s.id));
        assertEquals(404,r.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());claim(r,s.id,1,k);
        assertEquals("CANCELLED",state(s.id));assertEquals(1,audits(s.id));
    }
    @Test void claimRacingWithdrawalLeavesNoReadablePendingTask() throws Exception {
        var s=submitted();var r=account("MODERATOR");
        var results=race(()->r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,key()).statusCode(),
            ()->s.owner.send("POST",ownerRoot(s)+"/"+s.id+"/withdraw",Map.of("expectedVersion",3,"reason","并发撤回测试"),true,key()).statusCode());
        assertTrue(Set.of(200,409).contains(results.get(0)));assertEquals(200,results.get(1));assertEquals("WITHDRAWN",state(s.id));
        assertEquals(404,r.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());
        assertEquals(results.get(0)==200?1:0,audits(s.id));
    }
    @Test void claimRacingDissolutionCannotResurrectAClosedTeam() throws Exception {
        var s=submitted();var r=account("MODERATOR");
        var results=race(()->r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,key()).statusCode(),
            ()->s.owner.send("POST","/me/teams/"+s.team+"/dissolve",Map.of("expectedVersion",3,"reason","并发解散测试"),true,key()).statusCode());
        assertTrue(Set.of(200,409).contains(results.get(0)));assertEquals(200,results.get(1));assertEquals("CANCELLED",state(s.id));
        assertEquals(404,r.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());
        assertEquals(results.get(0)==200?1:0,audits(s.id));
    }
    @Test void notificationFailureRollsBackAssignmentAuditAndReceiptThenSameKeyCanSucceed() throws Exception {
        var s=submitted();var r=account("MODERATOR");String k=key();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled assignment notification failure")).doCallRealMethod().when(target)
            .publishRecruitmentAssignment(r.user,scope,revision,s.id);
        assertEquals(500,r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",1),true,k).statusCode());
        assertEquals(1,version(s.id));assertNull(db.queryForObject("SELECT claimed_by FROM team_recruitment_submissions WHERE id=?",Long.class,s.id));
        assertEquals(0,audits(s.id));assertEquals(0,notices(r.user,s.id));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_RECRUITMENT_CLAIM'",Integer.class,r.user));
        claim(r,s.id,1,k);assertEquals(1,audits(s.id));
    }
    @Test void archivedSourceCanBeInspectedButClaimDoesNotRestoreOrApproveAnything() throws Exception {
        var s=submitted();var r=account("MODERATOR");db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertNotNull(find(r,s.id));claim(r,s.id,1,key());
        assertEquals(200,r.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());
        assertEquals("ARCHIVED",db.queryForObject("SELECT publication_status FROM competition_scopes WHERE id=?",String.class,scope));
        assertEquals("PENDING",state(s.id));
    }
    @Test void revokedReviewerRoleCannotUseOldSessionToReadOrClaim() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());
        db.update("DELETE FROM user_roles WHERE user_id=? AND role='MODERATOR'",r.user);
        var revoked=r.send("GET",ROOT,null,false,null);
        assertEquals(401,revoked.statusCode());assertEquals("SESSION_REVOKED",json.readTree(revoked.body()).get("code").asText());
        assertEquals(401,r.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());
        r.token();
        assertEquals(401,r.send("POST",ROOT+"/"+s.id+"/claim",Map.of("expectedVersion",2),true,key()).statusCode());
        var denial=assertThrows(com.competitionpartner.common.ApiException.class,()->reviewService.queue(r.user,1,20));
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN,denial.status());
        assertThrows(com.competitionpartner.common.ApiException.class,()->reviewService.claim(r.user,s.id,key(),new com.competitionpartner.modules.team.dto.RecruitmentReviewDtos.Claim(2L)));
    }
    @Test void mysqlConstraintsRejectPartialAndSelfAssignment() throws Exception {
        var s=submitted();var r=account("MODERATOR");
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_recruitment_submissions SET claimed_by=?,review_version=2 WHERE id=?",r.user,s.id));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_recruitment_submissions SET claimed_by=?,claimed_at=?,review_version=2 WHERE id=?",s.owner.user,Timestamp.from(NOW),s.id));
        assertEquals(1,version(s.id));
    }
    @Test void openApiSchemasDoNotCollideWithOwnerOrCompetitionContracts() throws Exception {
        var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());var spec=json.readTree(response.body());var schemas=spec.get("components").get("schemas");
        assertTrue(schemas.get("Draft").get("properties").has("identity"));
        assertTrue(schemas.get("RecruitmentReviewDetail").get("properties").has("snapshot"));
        assertTrue(schemas.get("RecruitmentSnapshot").get("properties").has("positions"));
        assertTrue(schemas.get("RecruitmentRejectRequest").get("properties").has("reason"));
        assertTrue(spec.get("paths").has("/api/v1/admin/team-recruitment-submissions/{id}/reject"));
        assertTrue(spec.get("paths").has("/api/v1/admin/team-recruitment-submissions/{id}/claim"));
    }
    @Test void queuePaginationAndCountFollowTheSameAssignmentAndConflictFilter() throws Exception {
        var r=account("MODERATOR");var first=submitted();var second=submitted();
        var page=data(r.send("GET",ROOT+"?page=1&size=1",null,false,null));
        assertEquals(2,page.get("total").asInt());assertEquals(1,page.get("items").size());
        assertEquals(Long.toString(first.id),page.get("items").get(0).get("id").asText());
        var other=account("MODERATOR");claim(other,first.id,1,key());
        page=data(r.send("GET",ROOT+"?page=1&size=1",null,false,null));
        assertEquals(1,page.get("total").asInt());assertEquals(Long.toString(second.id),page.get("items").get(0).get("id").asText());
    }

    @Test void rejectionStoresReasonThawsDraftAndNotifiesCaptain() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var result=reject(r,s.id,2,"  需要补充说明  ",key());
        assertEquals("REJECTED",result.get("state").asText());assertEquals(3,result.get("reviewVersion").asInt());
        var own=data(s.owner.send("GET",ownerRoot(s)+"/"+s.id,null,false,null));assertEquals("需要补充说明",own.get("closeReason").asText());assertFalse(own.get("closedAt").isNull());
        var team=data(s.owner.send("GET","/me/teams/"+s.team,null,false,null));assertEquals(4,team.get("version").asInt());assertEquals("DRAFT",team.get("reviewStatus").asText());assertEquals(1,team.get("memberCount").asInt());
        assertNull(find(r,s.id));assertEquals(404,r.send("GET",ROOT+"/"+s.id,null,false,null).statusCode());assertEquals(1,rejectionNotices(s.owner.user,s.id));assertEquals(0,rejectionNotices(r.user,s.id));
        assertEquals("需要补充说明",db.queryForObject("SELECT reason FROM team_recruitment_review_events WHERE submission_id=? AND action='REJECTED'",String.class,s.id));
    }
    @Test void rejectionRequiresAssignedIndependentStaffAndSession() throws Exception {
        var s=submitted("ADMIN");var r=account("MODERATOR");var other=account("ADMIN");
        assertEquals(404,rejectionResponse(r,s.id,2,"测试",key()).statusCode());claim(r,s.id,1,key());
        assertEquals(404,rejectionResponse(other,s.id,2,"测试",key()).statusCode());assertEquals(404,rejectionResponse(s.owner,s.id,2,"测试",key()).statusCode());
        var plain=account();assertEquals(403,rejectionResponse(plain,s.id,2,"测试",key()).statusCode());var guest=new Client();guest.token();assertEquals(401,rejectionResponse(guest,s.id,2,"测试",key()).statusCode());
        assertEquals(403,r.send("POST",ROOT+"/"+s.id+"/reject",Map.of("expectedVersion",2,"reason","测试"),false,key()).statusCode());assertEquals("PENDING",state(s.id));
    }
    @Test void rejectionValidatesReasonVersionKeyAndStrictInput() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());
        for(Object body:List.of(Map.of(),Map.of("expectedVersion",2,"reason"," "),Map.of("expectedVersion",2,"reason","长".repeat(801)),Map.of("expectedVersion",0,"reason","测试"),Map.of("expectedVersion",2,"reason","测试","actorId",r.user))) assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/reject",body,true,key()).statusCode());
        assertEquals(400,rejectionResponse(r,s.id,2,"测试",null).statusCode());assertEquals(400,rejectionResponse(r,s.id,2,"测试","short").statusCode());
        assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/reject?page=1",Map.of("expectedVersion",2,"reason","测试"),true,key()).statusCode());assertEquals(409,rejectionResponse(r,s.id,1,"测试",key()).statusCode());assertEquals("PENDING",state(s.id));
    }
    @Test void rejectionReplayIsHistoricalAndNeverDuplicatesOrReopens() throws Exception {
        var s=submitted();var r=account("MODERATOR");String ck=key();claim(r,s.id,1,ck);String k=key();var first=reject(r,s.id,2," 补充说明 ",k);
        assertEquals(first,reject(r,s.id,2,"补充说明",k));assertEquals(409,rejectionResponse(r,s.id,2,"其他原因",k).statusCode());assertEquals(409,rejectionResponse(r,s.id,3,"补充说明",key()).statusCode());
        claim(r,s.id,1,ck);assertEquals("REJECTED",state(s.id));assertEquals(2,audits(s.id));assertEquals(1,rejectionNotices(s.owner.user,s.id));
    }
    @Test void concurrentRejectionsHaveOneDecisionAndNotice() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var results=race(()->rejectionResponse(r,s.id,2,"说明A",key()).statusCode(),()->rejectionResponse(r,s.id,2,"说明B",key()).statusCode());
        assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(2,audits(s.id));assertEquals(1,rejectionNotices(s.owner.user,s.id));
    }
    @Test void rejectionRacingWithdrawalHasOneTerminalOutcome() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var results=race(()->rejectionResponse(r,s.id,2,"审核说明",key()).statusCode(),()->s.owner.send("POST",ownerRoot(s)+"/"+s.id+"/withdraw",Map.of("expectedVersion",3,"reason","撤回"),true,key()).statusCode());
        assertEquals(List.of(200,409),results.stream().sorted().toList());assertTrue(Set.of("REJECTED","WITHDRAWN").contains(state(s.id)));assertEquals(results.get(0)==200?2:1,audits(s.id));
    }
    @Test void rejectionRacingDissolutionCannotReleaseWrongMembership() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var results=race(()->rejectionResponse(r,s.id,2,"审核说明",key()).statusCode(),()->s.owner.send("POST","/me/teams/"+s.team+"/dissolve",Map.of("expectedVersion",3,"reason","解散"),true,key()).statusCode());
        assertEquals(List.of(200,409),results.stream().sorted().toList());assertTrue(Set.of("REJECTED","CANCELLED").contains(state(s.id)));assertEquals(results.get(0)==200?1:0,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,s.team));
    }
    @Test void cancelledAndWithdrawnTasksCannotBeRejected() throws Exception {
        var r=account("MODERATOR");var a=submitted();claim(r,a.id,1,key());withdraw(a);assertEquals(409,rejectionResponse(r,a.id,2,"迟到审核",key()).statusCode());
        var b=submitted();claim(r,b.id,1,key());dissolve(b);assertEquals(409,rejectionResponse(r,b.id,2,"迟到审核",key()).statusCode());
    }
    @Test void rejectionNotificationFailureRollsBackEveryWrite() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());String k=key();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled rejection notification failure")).doCallRealMethod().when(target).publishRecruitmentRejection(s.owner.user,scope,revision,s.team,s.id);
        assertEquals(500,rejectionResponse(r,s.id,2,"补充说明",k).statusCode());assertEquals("PENDING",state(s.id));assertEquals(2,version(s.id));assertEquals(1,audits(s.id));assertEquals(0,rejectionNotices(s.owner.user,s.id));
        assertEquals(3,data(s.owner.send("GET","/me/teams/"+s.team,null,false,null)).get("version").asInt());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_RECRUITMENT_REJECT'",Integer.class,r.user));reject(r,s.id,2,"补充说明",k);
    }
    @Test void editingAfterRejectionPreservesOldContentAndReplayCannotThawNewPending() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());String k=key();reject(r,s.id,2,"需要修改",k);
        var content=Map.of("expectedCompetitionRevisionId",revision,"name","自动化修订（非真实）","goal","修改后的新目标","capacity",3,"recruitmentDeadline",NOW.plusSeconds(1800).toString(),"eligibilityAcknowledged",true);
        data(s.owner.send("PUT","/me/teams/"+s.team+"/recruitment-draft",Map.of("expectedVersion",4,"content",content,"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(Map.of("code","DEV","title","新岗位名","targetCount",3,"skills",List.of()))),true,key()));
        long next=data(s.owner.send("POST",ownerRoot(s),Map.of("expectedVersion",5,"eligibilityAcknowledged",true),true,key())).get("id").asLong();assertNotEquals(s.id,next);
        var old=data(s.owner.send("GET",ownerRoot(s)+"/"+s.id,null,false,null));assertEquals("测试目标（非真实招募）",old.get("goal").asText());assertEquals("需要修改",old.get("closeReason").asText());assertEquals("Java",old.get("positions").get(0).get("skills").get(0).get("name").asText());
        reject(r,s.id,2,"需要修改",k);assertEquals("PENDING",state(next));assertEquals(6,data(s.owner.send("GET","/me/teams/"+s.team,null,false,null)).get("version").asInt());
    }
    @Test void archivedSourceMayBeRejectedButNotRestoredOrResubmitted() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);reject(r,s.id,2,"来源已归档",key());
        assertEquals("ARCHIVED",db.queryForObject("SELECT publication_status FROM competition_scopes WHERE id=?",String.class,scope));assertEquals(404,s.owner.send("POST",ownerRoot(s),Map.of("expectedVersion",4,"eligibilityAcknowledged",true),true,key()).statusCode());assertEquals("REJECTED",state(s.id));
    }
    @Test void sqlRejectsUnassignedMissingReasonAndWrongDecisionActor() throws Exception {
        var s=submitted();var r=account("MODERATOR");var other=account();
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_recruitment_submissions SET state='REJECTED',review_version=3,closed_by=?,closed_at=?,close_reason='测试' WHERE id=?",r.user,Timestamp.from(NOW),s.id));claim(r,s.id,1,key());
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_recruitment_submissions SET state='REJECTED',review_version=3,closed_by=?,closed_at=?,close_reason='测试' WHERE id=?",other.user,Timestamp.from(NOW),s.id));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_recruitment_review_events(submission_id,actor_id,action,review_version,created_at) VALUES(?,?,'REJECTED',3,?)",s.id,r.user,Timestamp.from(NOW)));assertEquals("PENDING",state(s.id));
    }
    JsonNode reject(Client c,long id,long version,String reason,String k) throws Exception {return data(rejectionResponse(c,id,version,reason,k));}
    HttpResponse<String> rejectionResponse(Client c,long id,long version,String reason,String k) throws Exception {return c.send("POST",ROOT+"/"+id+"/reject",Map.of("expectedVersion",version,"reason",reason),true,k);}
    int rejectionNotices(long actor,long id){return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND event_key=?",Integer.class,actor,"recruitment-rejection:"+id);}

    @Test void readinessPassStillRequiresManualReviewAndDoesNotMutate() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var result=readiness(r,s.id);
        assertTrue(result.get("automaticChecksPassed").asBoolean());assertTrue(result.get("manualChecksRequired").asBoolean());assertEquals(0,result.get("issues").size());
        assertEquals("PENDING",state(s.id));assertEquals(2,version(s.id));assertEquals(1,audits(s.id));assertEquals(1,notices(r.user,s.id));
        readiness(r,s.id);assertEquals(1,audits(s.id));assertEquals(3,data(s.owner.send("GET","/me/teams/"+s.team,null,false,null)).get("version").asInt());
    }
    @Test void readinessRequiresAssignedIndependentStaff() throws Exception {
        var s=submitted("ADMIN");var r=account("MODERATOR");var other=account("ADMIN");
        assertEquals(404,r.send("GET",ROOT+"/"+s.id+"/readiness",null,false,null).statusCode());claim(r,s.id,1,key());
        for(var c:List.of(s.owner,other))assertEquals(404,c.send("GET",ROOT+"/"+s.id+"/readiness",null,false,null).statusCode());
        assertEquals(401,new Client().send("GET",ROOT+"/"+s.id+"/readiness",null,false,null).statusCode());
        assertEquals(403,account().send("GET",ROOT+"/"+s.id+"/readiness",null,false,null).statusCode());
    }
    @Test void readinessRejectsQueryAndMalformedIdentifiers() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());
        assertEquals(400,r.send("GET",ROOT+"/"+s.id+"/readiness?expectedVersion=2",null,false,null).statusCode());
        assertEquals(400,r.send("GET",ROOT+"/0/readiness",null,false,null).statusCode());
    }
    @Test void readinessDetectsEveryNonPublicSourceWithoutRestoringIt() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());
        for(String state:List.of("SUSPENDED","ARCHIVED","UNPUBLISHED")){
            db.update("UPDATE competition_scopes SET publication_status=? WHERE id=?",state,scope);assertIssue(readiness(r,s.id),"SOURCE_NOT_PUBLIC");
            assertEquals(state,db.queryForObject("SELECT publication_status FROM competition_scopes WHERE id=?",String.class,scope));
        }
    }
    @Test void readinessDetectsChangedPublishedRevision() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());
        long sourceOwner=db.queryForObject("SELECT submitted_by FROM competition_revisions WHERE id=?",Long.class,revision);
        long next=insert("INSERT INTO competition_revisions(scope_id,submitted_by,revision_no,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,2,'新演示修订','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,sourceOwner,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",next,next,scope);
        assertIssue(readiness(r,s.id),"SOURCE_RULES_CHANGED_OR_CLOSED");assertEquals("PENDING",state(s.id));
    }
    @Test void readinessDetectsClosedOrSuspendedSourceRules() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());
        db.update("UPDATE competition_revisions SET registration_suspension='SUSPENDED' WHERE id=?",revision);assertIssue(readiness(r,s.id),"SOURCE_RULES_CHANGED_OR_CLOSED");
        db.update("UPDATE competition_revisions SET registration_suspension='UNREPORTED',registration_closes_at=? WHERE id=?",Timestamp.from(NOW),revision);assertIssue(readiness(r,s.id),"SOURCE_RULES_CHANGED_OR_CLOSED");
    }
    @Test void readinessDetectsCapacityAndRecruitmentDeadline() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());
        db.update("UPDATE competition_revisions SET max_members=2 WHERE id=?",revision);assertIssue(readiness(r,s.id),"CAPACITY_OUTSIDE_RULES");
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW),s.id);assertIssue(readiness(r,s.id),"RECRUITMENT_EXPIRED");
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusSeconds(7200)),s.id);assertIssue(readiness(r,s.id),"DEADLINE_AFTER_REGISTRATION");
    }
    @Test void readinessDetectsStaleTeamMissingMemberAndSnapshotCoverage() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());
        db.update("UPDATE teams SET version=version+1 WHERE id=?",s.team);assertIssue(readiness(r,s.id),"TEAM_VERSION_CHANGED");
        db.update("DELETE FROM active_memberships WHERE team_id=?",s.team);assertIssue(readiness(r,s.id),"TEAM_MEMBERSHIP_UNSUPPORTED");
        db.update("UPDATE team_submission_positions SET target_count=2 WHERE submission_id=?",s.id);assertIssue(readiness(r,s.id),"POSITIONS_INCOMPLETE");
    }
    @Test void readinessDetectsDisabledSkillAndDisallowsClosedTask() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());long skill=db.queryForObject("SELECT id FROM skills WHERE code='JAVA'",Long.class);
        try{db.update("UPDATE skills SET enabled=FALSE WHERE id=?",skill);assertIssue(readiness(r,s.id),"SKILL_UNAVAILABLE");}finally{db.update("UPDATE skills SET enabled=TRUE WHERE id=?",skill);}
        reject(r,s.id,2,"测试关闭",key());assertEquals(404,r.send("GET",ROOT+"/"+s.id+"/readiness",null,false,null).statusCode());
    }
    JsonNode readiness(Client c,long id) throws Exception{return data(c.send("GET",ROOT+"/"+id+"/readiness",null,false,null));}
    void assertIssue(JsonNode result,String code){assertFalse(result.get("automaticChecksPassed").asBoolean());assertTrue(result.get("manualChecksRequired").asBoolean());assertTrue(result.get("issues").toString().contains("\""+code+"\""),result.toString());}

    @Test void approvalStoresBoundPointerAndManualAuditWithoutPublishing() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var result=approve(r,s.id,key());assertEquals("APPROVED",result.get("state").asText());assertEquals(4,result.get("teamVersion").asInt());
        assertEquals(s.id,db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,s.team));assertEquals("APPROVED",data(s.owner.send("GET","/me/teams/"+s.team,null,false,null)).get("reviewStatus").asText());
        assertEquals("APPROVED",data(s.owner.send("GET",ownerRoot(s)+"/"+s.id,null,false,null)).get("state").asText());assertEquals(1,approvalNotices(s.owner.user,s.id));assertEquals(2,audits(s.id));
        assertTrue(db.queryForObject("SELECT checks_json FROM team_recruitment_review_events WHERE submission_id=? AND action='APPROVED'",String.class,s.id).contains("sourceChecked"));
        assertEquals(409,s.owner.send("POST",ownerRoot(s),Map.of("expectedVersion",4,"eligibilityAcknowledged",true),true,key()).statusCode());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,s.team));
    }
    @Test void approvalRequiresAllExplicitManualChecksAndNoClientPrecheckFlag() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var body=approvalBody();body.remove("checks");assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/approve",body,true,key()).statusCode());
        for(String field:List.of("sourceChecked","eligibilityChecked","positionsChecked","contentSafetyChecked")){body=approvalBody();var checks=new HashMap<String,Object>(Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true));checks.put(field,false);body.put("checks",checks);assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/approve",body,true,key()).statusCode());}
        body=approvalBody();body.put("automaticChecksPassed",true);assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/approve",body,true,key()).statusCode());body=approvalBody();body.put("reason"," ");assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/approve",body,true,key()).statusCode());
    }
    @Test void approvalNeedsAssignedIndependentCurrentRoleCsrfAndKey() throws Exception {
        var s=submitted("ADMIN");var r=account("MODERATOR");var other=account("ADMIN");assertEquals(404,approvalResponse(r,s.id,key()).statusCode());claim(r,s.id,1,key());
        assertEquals(404,approvalResponse(other,s.id,key()).statusCode());assertEquals(404,approvalResponse(s.owner,s.id,key()).statusCode());assertEquals(403,approvalResponse(account(),s.id,key()).statusCode());
        assertEquals(403,r.send("POST",ROOT+"/"+s.id+"/approve",approvalBody(),false,key()).statusCode());assertEquals(400,approvalResponse(r,s.id,null).statusCode());assertEquals(400,r.send("POST",ROOT+"/"+s.id+"/approve?x=1",approvalBody(),true,key()).statusCode());
    }
    @Test void approvalRechecksSourceAfterSuccessfulPreview() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());assertTrue(readiness(r,s.id).get("automaticChecksPassed").asBoolean());db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertEquals(409,approvalResponse(r,s.id,key()).statusCode());assertEquals("PENDING",state(s.id));assertNull(db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,s.team));assertEquals(1,audits(s.id));
    }
    @Test void approvalRechecksExpiredDeadlineAndDisabledSkills() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW),s.id);assertEquals(409,approvalResponse(r,s.id,key()).statusCode());
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusSeconds(1800)),s.id);long skill=db.queryForObject("SELECT id FROM skills WHERE code='JAVA'",Long.class);try{db.update("UPDATE skills SET enabled=FALSE WHERE id=?",skill);assertEquals(409,approvalResponse(r,s.id,key()).statusCode());}finally{db.update("UPDATE skills SET enabled=TRUE WHERE id=?",skill);}
    }
    @Test void approvalRechecksTeamVersionAndPositionCoverage() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());db.update("UPDATE teams SET version=version+1 WHERE id=?",s.team);assertEquals(409,approvalResponse(r,s.id,key()).statusCode());db.update("UPDATE teams SET version=version-1 WHERE id=?",s.team);db.update("UPDATE team_submission_positions SET target_count=2 WHERE submission_id=?",s.id);assertEquals(409,approvalResponse(r,s.id,key()).statusCode());
    }
    @Test void approvalReplayAfterDissolutionNeverRestoresTeam() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());String k=key();var result=approve(r,s.id,k);assertEquals(result,approve(r,s.id,k));
        var changed=approvalBody();changed.put("reason","另一说明");assertEquals(409,r.send("POST",ROOT+"/"+s.id+"/approve",changed,true,k).statusCode());
        data(s.owner.send("POST","/me/teams/"+s.team+"/dissolve",Map.of("expectedVersion",4,"reason","测试解散"),true,key()));approve(r,s.id,k);assertEquals("DISSOLVED",db.queryForObject("SELECT lifecycle FROM teams WHERE id=?",String.class,s.team));assertEquals(1,approvalNotices(s.owner.user,s.id));
    }
    @Test void concurrentApprovalsHaveOneWinner() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var results=race(()->approvalResponse(r,s.id,key()).statusCode(),()->approvalResponse(r,s.id,key()).statusCode());assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(2,audits(s.id));assertEquals(1,approvalNotices(s.owner.user,s.id));
    }
    @Test void approvalRacingRejectionHasOneTerminalDecision() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var results=race(()->approvalResponse(r,s.id,key()).statusCode(),()->rejectionResponse(r,s.id,2,"测试",key()).statusCode());assertEquals(List.of(200,409),results.stream().sorted().toList());assertTrue(Set.of("APPROVED","REJECTED").contains(state(s.id)));assertEquals(2,audits(s.id));
    }
    @Test void approvalRacingWithdrawalCannotLeaveWrongPointer() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());var results=race(()->approvalResponse(r,s.id,key()).statusCode(),()->s.owner.send("POST",ownerRoot(s)+"/"+s.id+"/withdraw",Map.of("expectedVersion",3,"reason","测试"),true,key()).statusCode());assertEquals(List.of(200,409),results.stream().sorted().toList());assertEquals(results.get(0)==200?s.id:null,db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,s.team));
    }
    @Test void approvalNotificationFailureRollsBackPointerAuditVersionsAndReceipt() throws Exception {
        var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());String k=key();NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doThrow(new IllegalStateException("controlled approval notification failure")).doCallRealMethod().when(target).publishRecruitmentApproval(s.owner.user,scope,revision,s.team,s.id);
        assertEquals(500,approvalResponse(r,s.id,k).statusCode());assertEquals("PENDING",state(s.id));assertEquals(2,version(s.id));assertEquals(1,audits(s.id));assertNull(db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,s.team));assertEquals(0,approvalNotices(s.owner.user,s.id));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_RECRUITMENT_APPROVE'",Integer.class,r.user));approve(r,s.id,k);
    }
    @Test void approvedPointerCannotReferenceAnotherTeamSnapshot() throws Exception {
        var a=submitted();var b=submitted();assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE teams SET approved_submission_id=? WHERE id=?",a.id,b.team));
    }
    Map<String,Object> approvalBody(){var b=new HashMap<String,Object>();b.put("expectedVersion",2);b.put("reason","自动化审核演示，非真实运营核验");b.put("checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true));return b;}
    HttpResponse<String> approvalResponse(Client c,long id,String k)throws Exception{return c.send("POST",ROOT+"/"+id+"/approve",approvalBody(),true,k);}
    JsonNode approve(Client c,long id,String k)throws Exception{return data(approvalResponse(c,id,k));}
    int approvalNotices(long actor,long id){return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND event_key=?",Integer.class,actor,"recruitment-approval:"+id);}

    @Test void publicApprovedContractExcludesPrivateIdentityAndAudit() throws Exception {
        var s=approvedRecruitment();var value=publicDetail(s.team);var team=value.get("team");
        assertEquals(Set.of("id","scopeId","competitionRevisionId","recruitmentVersion","name","goal","capacity","memberCount","recruitmentDeadline","cooperationMode","cityText","approvedAt"),fields(team));
        assertEquals(Set.of("team","captainPositionCode","positions"),fields(value));assertEquals(1,team.get("memberCount").asInt());assertEquals(Long.toString(s.team),team.get("id").asText());
        assertEquals(Set.of("code","title","targetCount","requirementsText","skills"),fields(value.get("positions").get(0)));
        var skill=value.get("positions").get(0).get("skills").get(0);assertEquals(Set.of("skillId","name","domain","requiredLevel","importance","hardRequired"),fields(skill));
        var page=publicList(1,20);assertEquals(1,page.get("total").asInt());assertEquals(team,page.get("items").get(0));
        assertEquals(401,new Client().send("GET",ownerRoot(s)+"/"+s.id,null,false,null).statusCode());
    }
    @Test void publicUnapprovedAndAllNegativeTerminalStatesStayHidden() throws Exception {
        var pending=submitted();hidden(pending);var reviewer=account("MODERATOR");claim(reviewer,pending.id,1,key());hidden(pending);reject(reviewer,pending.id,2,"内部测试理由",key());hidden(pending);
        var withdrawn=submitted();data(withdrawn.owner.send("POST",ownerRoot(withdrawn)+"/"+withdrawn.id+"/withdraw",Map.of("expectedVersion",3,"reason","测试撤回"),true,key()));hidden(withdrawn);
        var cancelled=submitted();data(cancelled.owner.send("POST","/me/teams/"+cancelled.team+"/dissolve",Map.of("expectedVersion",3,"reason","测试解散"),true,key()));hidden(cancelled);
    }
    @Test void publicPointerDoesNotOverrideUnapprovedSubmissionState() throws Exception {
        var s=submitted();db.update("UPDATE teams SET approved_submission_id=? WHERE id=?",s.id,s.team);hidden(s);
        var r=account("MODERATOR");claim(r,s.id,1,key());reject(r,s.id,2,"测试驳回",key());hidden(s);
    }
    @Test void publicRevalidationHidesEveryNonPublicSource() throws Exception {
        var s=approvedRecruitment();for(String state:List.of("SUSPENDED","ARCHIVED","UNPUBLISHED")){
            db.update("UPDATE competition_scopes SET publication_status=? WHERE id=?",state,scope);hidden(s);assertEquals("APPROVED",state(s.id));
        }
    }
    @Test void publicNewApprovedSourceVersionHidesStaleRecruitment() throws Exception {
        var s=approvedRecruitment();long owner=db.queryForObject("SELECT submitted_by FROM competition_revisions WHERE id=?",Long.class,revision);
        long next=insert("INSERT INTO competition_revisions(scope_id,submitted_by,revision_no,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,2,'新演示版本','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,owner,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",next,next,scope);hidden(s);
    }
    @Test void publicRecruitmentDeadlineUsesStrictCurrentBoundary() throws Exception {
        var s=approvedRecruitment();db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusNanos(1000)),s.id);assertEquals(1,publicList(1,20).get("total").asInt());
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW),s.id);hidden(s);
    }
    @Test void publicRegistrationClosureAndSuspensionHideRecruitment() throws Exception {
        var s=approvedRecruitment();db.update("UPDATE competition_revisions SET registration_suspension='SUSPENDED' WHERE id=?",revision);hidden(s);
        db.update("UPDATE competition_revisions SET registration_suspension='UNREPORTED',registration_closes_at=? WHERE id=?",Timestamp.from(NOW),revision);hidden(s);
    }
    @Test void publicEndedCancelledAndIndividualSourcesHideRecruitment() throws Exception {
        var s=approvedRecruitment();for(String progress:List.of("ENDED","CANCELLED")){db.update("UPDATE competition_revisions SET event_progress=? WHERE id=?",progress,revision);hidden(s);}
        db.update("UPDATE competition_revisions SET event_progress='UNREPORTED',entry_mode='INDIVIDUAL',min_members=1,max_members=1 WHERE id=?",revision);hidden(s);
    }
    @Test void publicChangedCapacityAndSourceDeadlineApplyToListAndDetail() throws Exception {
        var s=approvedRecruitment();db.update("UPDATE competition_revisions SET max_members=2 WHERE id=?",revision);hidden(s);
        db.update("UPDATE competition_revisions SET min_members=4,max_members=5 WHERE id=?",revision);hidden(s);
        db.update("UPDATE competition_revisions SET min_members=2,registration_closes_at=? WHERE id=?",Timestamp.from(NOW.plusSeconds(900)),revision);hidden(s);
    }
    @Test void publicDissolutionKeepsApprovedHistoryWithoutVisibility() throws Exception {
        var s=approvedRecruitment();data(s.owner.send("POST","/me/teams/"+s.team+"/dissolve",Map.of("expectedVersion",4,"reason","公开读取测试结束"),true,key()));hidden(s);
        assertEquals("APPROVED",state(s.id));assertEquals(s.id,db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,s.team));
    }
    @Test void publicInactiveCaptainIsNotAdvertised() throws Exception {
        var s=approvedRecruitment();db.update("UPDATE users SET status='DISABLED' WHERE id=?",s.owner.user);hidden(s);
    }
    @Test void publicMissingOrEndedCaptainOccupancyIsNotAdvertised() throws Exception {
        var s=approvedRecruitment();db.update("UPDATE team_memberships SET left_at=?,end_action='ENDED',end_reason='测试异常关系' WHERE team_id=?",Timestamp.from(NOW),s.team);hidden(s);
        db.update("UPDATE team_memberships SET left_at=NULL,end_action=NULL,end_reason=NULL WHERE team_id=?",s.team);db.update("DELETE FROM active_memberships WHERE team_id=?",s.team);hidden(s);
    }
    @Test void publicDisabledSkillsDoNotLeakThroughHistoricalSnapshot() throws Exception {
        var s=approvedRecruitment();long skill=db.queryForObject("SELECT id FROM skills WHERE code='JAVA'",Long.class);
        try{db.update("UPDATE skills SET enabled=FALSE WHERE id=?",skill);hidden(s);}finally{db.update("UPDATE skills SET enabled=TRUE WHERE id=?",skill);}
    }
    @Test void publicFullCapacityIsNotAdvertisedAsOpenRecruitment() throws Exception {
        var s=approvedRecruitment();db.update("UPDATE competition_revisions SET min_members=1 WHERE id=?",revision);
        db.update("UPDATE team_recruitment_submissions SET capacity=1 WHERE id=?",s.id);db.update("UPDATE team_submission_positions SET target_count=1 WHERE submission_id=?",s.id);hidden(s);
    }
    @Test void publicIncompleteSnapshotPositionsAreNotAdvertised() throws Exception {
        var s=approvedRecruitment();db.update("UPDATE team_submission_positions SET target_count=2 WHERE submission_id=?",s.id);hidden(s);
    }
    @Test void publicPendingNewSubmissionSuspendsOldApprovedPointer() throws Exception {
        var s=approvedRecruitment();db.update("""
            INSERT INTO team_recruitment_submissions(team_id,scope_id,competition_revision_id,submitted_version,submitted_by,name,goal,capacity,recruitment_deadline,cooperation_mode,city_text,captain_position_code,created_at)
            SELECT team_id,scope_id,competition_revision_id,submitted_version+1,submitted_by,'未审演示标题',goal,capacity,recruitment_deadline,cooperation_mode,city_text,captain_position_code,created_at FROM team_recruitment_submissions WHERE id=?
            """,s.id);hidden(s);
    }
    @Test void publicReadsApprovedSnapshotRatherThanMutableDraft() throws Exception {
        var s=approvedRecruitment();var old=publicDetail(s.team);
        db.update("UPDATE team_revisions SET name='私有未审标题',goal='私有未审目标' WHERE team_id=?",s.team);
        db.update("UPDATE team_positions SET title='私有未审岗位' WHERE team_id=?",s.team);
        assertEquals(old,publicDetail(s.team));assertFalse(publicList(1,20).toString().contains("私有未审"));
    }
    @Test void publicPaginationAndTotalsExcludeHiddenRowsAndBreakTiesByTeamId() throws Exception {
        var a=approvedRecruitment();var b=approvedRecruitment();var pending=submitted();
        var page1=publicList(1,1);var page2=publicList(2,1);assertEquals(2,page1.get("total").asInt());assertEquals(2,page2.get("total").asInt());
        assertEquals(Long.toString(b.team),page1.get("items").get(0).get("id").asText());assertEquals(Long.toString(a.team),page2.get("items").get(0).get("id").asText());
        assertTrue(publicList(3,1).get("items").isEmpty());assertEquals(404,new Client().send("GET","/teams/"+pending.team,null,false,null).statusCode());
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW),b.id);assertEquals(1,publicList(1,20).get("total").asInt());
    }
    @Test void publicStrictParametersDoNotExpandPrivateOrWritePermissions() throws Exception {
        var client=new Client();var s=approvedRecruitment();String list="/competitions/"+scope+"/teams";
        for(String query:List.of("?page=0","?size=0","?size=51","?page=x","?size=","?page=1&page=2","?actor=1","?sort=name"))assertEquals(400,client.send("GET",list+query,null,false,null).statusCode());
        for(String id:List.of("0","-1","abc","9223372036854775808"))assertEquals(400,client.send("GET","/teams/"+id,null,false,null).statusCode());
        assertEquals(400,client.send("GET","/teams/"+s.team+"?includePrivate=true",null,false,null).statusCode());assertEquals(404,client.send("GET","/teams/9223372036854775807",null,false,null).statusCode());
        for(String privatePath:List.of("/me/teams","/me/teams/"+s.team,ROOT))assertEquals(401,client.send("GET",privatePath,null,false,null).statusCode());
        assertEquals(403,client.send("POST","/competitions/"+scope+"/teams",Map.of(),false,null).statusCode());assertEquals(0,data(client.send("GET","/competitions/9223372036854775807/teams",null,false,null)).get("total").asInt());
    }
    @Test void publicRepeatedReadsAreNoStoreAndNeverWriteReceiptsOrEvents() throws Exception {
        var s=approvedRecruitment();long receipts=db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class);
        for(int i=0;i<2;i++){var response=new Client().send("GET","/teams/"+s.team,null,false,null);assertEquals(200,response.statusCode());assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));publicList(1,20);
            var global=new Client().send("GET","/teams",null,false,null);assertTrue(global.headers().firstValue("Cache-Control").orElse("").contains("no-store"));assertEquals(1,data(global).get("total").asInt());}
        assertEquals(receipts,db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class));assertEquals(2,audits(s.id));assertEquals(4,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,s.team));assertEquals(1,approvalNotices(s.owner.user,s.id));
    }
    tools.jackson.databind.JsonNode search(String query)throws Exception {
        return data(new Client().send("GET","/competitions/"+scope+"/teams?"+query,null,false,null));
    }
    String encoded(String text){return java.net.URLEncoder.encode(text,java.nio.charset.StandardCharsets.UTF_8);}
    void label(Submitted s,String name,String goal,String mode){
        db.update("UPDATE team_recruitment_submissions SET name=?,goal=?,cooperation_mode=?,city_text=? WHERE id=?",name,goal,mode,mode.equals("ONLINE")?null:"合成城市",s.id());
    }
    @Test void searchMatchesApprovedNamesAndGoalsButNeverDraftText()throws Exception {
        var a=approvedRecruitment();var b=approvedRecruitment();label(a,"合成星河设计","合成目标","ONLINE");label(b,"普通合成团队","合成数学协作","ONLINE");
        assertEquals(Long.toString(a.team()),search("q="+encoded(" 星河 ")).get("items").get(0).get("id").asText());
        assertEquals(Long.toString(b.team()),search("q="+encoded("数学")).get("items").get(0).get("id").asText());
        db.update("UPDATE team_revisions SET name='私有秘密关键词',goal='私有秘密关键词' WHERE team_id=?",a.team());
        assertEquals(0,search("q="+encoded("私有秘密关键词")).get("total").asInt());
    }
    @Test void searchTreatsWildcardsAndEscapeCharacterAsLiteralText()throws Exception {
        var a=approvedRecruitment();approvedRecruitment();label(a,"合成100%_!队","合成目标","ONLINE");
        for(String q:java.util.List.of("%","_","!","%_!"))assertEquals(1,search("q="+encoded(q)).get("total").asInt(),q);
        assertEquals(0,search("q="+encoded("' OR 1=1 --")).get("total").asInt());
    }
    @Test void searchCombinesKeywordWithExactMode()throws Exception {
        var a=approvedRecruitment();var b=approvedRecruitment();label(a,"合成相同关键词","目标","ONLINE");label(b,"合成相同关键词","目标","OFFLINE");
        assertEquals(2,search("q="+encoded("相同关键词")).get("total").asInt());
        var filtered=search("q="+encoded("相同关键词")+"&cooperationMode=OFFLINE");
        assertEquals(1,filtered.get("total").asInt());assertEquals(Long.toString(b.team()),filtered.get("items").get(0).get("id").asText());
        assertEquals(0,search("cooperationMode=HYBRID").get("total").asInt());
    }
    @Test void deadlineOrderAndTotalsAreStable()throws Exception {
        var a=approvedRecruitment();var b=approvedRecruitment();
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",java.sql.Timestamp.from(NOW.plusSeconds(900)),a.id());
        var first=search("sort=DEADLINE_ASC&size=1&page=1");var second=search("sort=DEADLINE_ASC&size=1&page=2");
        assertEquals(2,first.get("total").asInt());assertEquals(2,second.get("total").asInt());
        assertEquals(Long.toString(a.team()),first.get("items").get(0).get("id").asText());assertEquals(Long.toString(b.team()),second.get("items").get(0).get("id").asText());
        assertTrue(search("sort=DEADLINE_ASC&size=1&page=3").get("items").isEmpty());
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",java.sql.Timestamp.from(NOW.plusSeconds(900)),b.id());
        assertEquals(Long.toString(b.team()),search("sort=DEADLINE_ASC").get("items").get(0).get("id").asText());
        assertEquals(publicList(1,20),search("sort=APPROVED_DESC"));
    }
    @Test void filtersCannotExposePendingClosedOrExpiredRows()throws Exception {
        var visible=approvedRecruitment();var pending=submitted();label(visible,"合成同名目标","目标","ONLINE");label(pending,"合成同名目标","目标","ONLINE");
        String q="q="+encoded("同名目标");assertEquals(1,search(q).get("total").asInt());
        db.update("UPDATE teams SET recruitment_status='CLOSED' WHERE id=?",visible.team());assertEquals(0,search(q).get("total").asInt());
        db.update("UPDATE teams SET recruitment_status='OPEN' WHERE id=?",visible.team());
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",java.sql.Timestamp.from(NOW),visible.id());assertEquals(0,search(q).get("total").asInt());
    }
    @Test void invalidSearchFailsEvenForUnavailableScope()throws Exception {
        for(String q:java.util.List.of("q=","q=%20","q="+encoded("长".repeat(101)),"q=%0Ahi","sort=name","sort=","cooperationMode=online","cooperationMode=","q=a&q=b","sort=APPROVED_DESC&sort=DEADLINE_ASC","role=ADMIN")) {
            assertEquals(400,new Client().send("GET","/competitions/"+scope+"/teams?"+q,null,false,null).statusCode(),q);
            assertEquals(400,new Client().send("GET","/competitions/9223372036854775807/teams?"+q,null,false,null).statusCode(),q);
        }
    }
    @Test void archivedScopeIsEmptyAndUnicodeLimitCountsCodePoints()throws Exception {
        approvedRecruitment();assertEquals(0,search("q="+encoded("😀".repeat(100))).get("total").asInt());
        db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertEquals(0,search("cooperationMode=ONLINE&sort=DEADLINE_ASC").get("total").asInt());
    }

    JsonNode discover(String query)throws Exception{return data(new Client().send("GET","/teams"+(query.isEmpty()?"":"?"+query),null,false,null));}
    Set<Long> discoveredIds(JsonNode page){var ids=new HashSet<Long>();for(var item:page.get("items"))ids.add(item.get("id").asLong());return ids;}
    Submitted approvedElsewhere()throws Exception {
        long originalScope=scope,originalRevision=revision;
        var owner=account();
        long otherSeries=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,?,'合成来源，非真实主办方')",owner.user,"跨赛事测试-"+key());
        int sourceIndex=extraSources.size();extraSources.add(new Source(otherSeries,0,0,0));
        long otherEvent=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'other','合成届次')",otherSeries,owner.user);
        extraSources.set(sourceIndex,new Source(otherSeries,otherEvent,0,0));
        long otherScope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",otherEvent,owner.user);
        extraSources.set(sourceIndex,new Source(otherSeries,otherEvent,otherScope,0));
        long otherRevision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'跨赛事合成来源','ARTS','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",otherScope,owner.user,Timestamp.from(NOW.plusSeconds(3600)));
        extraSources.set(sourceIndex,new Source(otherSeries,otherEvent,otherScope,otherRevision));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",otherRevision,otherRevision,otherScope);
        try{scope=otherScope;revision=otherRevision;return approvedRecruitment();}
        finally{scope=originalScope;revision=originalRevision;}
    }
    JsonNode activity() throws Exception {
        return data(new Client().send("GET","/teams/active-competitions",null,false,null));
    }

    @Test void homeRanksOnlyPublicTeamsWithVacanciesByScopeAndRejectsPrivateFilters() throws Exception {
        assertTrue(activity().isEmpty());
        assertEquals(400,new Client().send("GET","/teams/active-competitions?actorId=1",null,false,null).statusCode());
        var first=approvedRecruitment();
        approvedRecruitment();
        approvedElsewhere();approvedElsewhere();approvedElsewhere();
        var items=activity();
        assertEquals(3,items.size());
        var top=items.get(0);
        assertEquals(Set.of("scopeId","title","scopeName","categoryCode","teamCount"),fields(top));
        assertTrue(top.get("scopeId").isTextual());
        assertEquals(scope,top.get("scopeId").asLong());
        assertEquals(2,top.get("teamCount").asLong());
        assertEquals(1,items.get(1).get("teamCount").asInt());
        assertTrue(items.get(1).get("scopeId").asLong()>items.get(2).get("scopeId").asLong());
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW),first.id());
        assertEquals(1,activity().get(0).get("teamCount").asLong());
    }

    @Test void homeRemovesUnavailableRecruitmentWithoutDeletingHistory() throws Exception {
        var item=approvedRecruitment();
        assertEquals(1,activity().size());
        db.update("UPDATE competition_revisions SET registration_suspension='SUSPENDED' WHERE id=?",revision);
        assertTrue(activity().isEmpty());
        db.update("UPDATE competition_revisions SET registration_suspension='UNREPORTED' WHERE id=?",revision);
        assertEquals(1,activity().size());
        db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertTrue(activity().isEmpty());
        assertEquals("APPROVED",state(item.id()));
    }

    @Test void nationwideDiscoveryUnitesDifferentSeriesWithoutIdentityOrPrivateFields()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();var value=discover("");
        assertEquals(2,value.get("total").asInt());assertEquals(Set.of(a.team(),b.team()),discoveredIds(value));
        assertEquals(publicDetail(b.team()).get("team"),value.get("items").get(0));
        assertEquals(Set.of("items","page","size","total"),fields(value));
        for(var item:value.get("items")){
            assertEquals(Set.of("id","scopeId","competitionRevisionId","recruitmentVersion","name","goal","capacity","memberCount","recruitmentDeadline","cooperationMode","cityText","approvedAt"),fields(item));
            assertEquals(publicDetail(item.get("id").asLong()).get("team"),item);
        }
        assertNotEquals(value.get("items").get(0).get("scopeId"),value.get("items").get(1).get("scopeId"));
        assertEquals(1,publicList(1,20).get("total").asInt());
    }
    @Test void nationwideFiltersBeforePagingAndCountsAcrossSources()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();var c=approvedElsewhere();
        label(a,"合成共同关键词","目标","OFFLINE");label(b,"合成共同关键词","目标","ONLINE");label(c,"合成无关词","目标","ONLINE");
        var all=discover("q="+encoded("共同关键词")+"&size=1&page=2");
        assertEquals(2,all.get("total").asInt());assertEquals(Set.of(a.team()),discoveredIds(all));
        var filtered=discover("q="+encoded("共同关键词")+"&cooperationMode=ONLINE&size=1");
        assertEquals(1,filtered.get("total").asInt());assertEquals(Set.of(b.team()),discoveredIds(filtered));
        var empty=discover("q="+encoded("共同关键词")+"&cooperationMode=ONLINE&size=1&page=2");
        assertEquals(1,empty.get("total").asInt());assertTrue(empty.get("items").isEmpty());
    }
    @Test void nationwideDeadlineSortAndDefaultTieBreakAreStableAcrossSources()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusSeconds(900)),a.id());
        assertEquals(Set.of(a.team()),discoveredIds(discover("sort=DEADLINE_ASC&size=1")));
        assertEquals(Set.of(b.team()),discoveredIds(discover("sort=DEADLINE_ASC&size=1&page=2")));
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusSeconds(900)),b.id());
        assertEquals(Set.of(b.team()),discoveredIds(discover("sort=DEADLINE_ASC&size=1")));
        assertEquals(discover(""),discover("sort=APPROVED_DESC"));
    }
    @Test void nationwideKeywordIsLiteralAndNeverSearchesPrivateDraftOrSourceTitle()throws Exception {
        var a=approvedRecruitment();approvedElsewhere();label(a,"合成100%_!队","合成目标","ONLINE");
        for(String q:List.of("%","_","!","%_!"))assertEquals(Set.of(a.team()),discoveredIds(discover("q="+encoded(q))));
        db.update("UPDATE team_revisions SET name='私有草稿暗号',goal='私有草稿暗号' WHERE team_id=?",a.team());
        for(String q:List.of("私有草稿暗号","跨赛事合成来源","' OR 1=1 --"))assertEquals(0,discover("q="+encoded(q)).get("total").asInt());
    }
    @Test void nationwideUnavailableSourceDoesNotHideAnotherValidSourceOrLeakCounts()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();
        for(String state:List.of("SUSPENDED","ARCHIVED","UNPUBLISHED")){
            db.update("UPDATE competition_scopes SET publication_status=? WHERE id=?",state,scope);
            var result=discover("");assertEquals(1,result.get("total").asInt());assertEquals(Set.of(b.team()),discoveredIds(result));
            assertEquals(0,publicList(1,20).get("total").asInt());
        }
        assertEquals("APPROVED",state(a.id()));
    }
    @Test void nationwideSourceDeadlineUsesTheSameMicrosecondBoundaryAsScopedReads()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();
        db.update("UPDATE competition_revisions SET registration_closes_at=? WHERE id=?",Timestamp.from(NOW.plusNanos(1000)),revision);
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusNanos(1000)),a.id());
        assertEquals(2,discover("").get("total").asInt());assertEquals(1,publicList(1,20).get("total").asInt());
        when(clock.instant()).thenReturn(NOW.plusNanos(1000));
        assertEquals(Set.of(b.team()),discoveredIds(discover("")));assertEquals(0,publicList(1,20).get("total").asInt());
        assertEquals("OPEN",db.queryForObject("SELECT recruitment_status FROM teams WHERE id=?",String.class,a.team()));
    }
    @Test void nationwideStrictQueriesRejectIdentityAndSqlWithoutExpandingWriteAccess()throws Exception {
        approvedRecruitment();
        for(String q:List.of("page=0","size=51","page=2147483648","page=1&page=2","q=","q=%20","q=%00","q="+encoded("😀".repeat(101)),"q=a&q=b","sort=name","sort=APPROVED_DESC&sort=DEADLINE_ASC","cooperationMode=online","scope=1","actorId=1","role=ADMIN","includePrivate=true"))
            assertEquals(400,new Client().send("GET","/teams?"+q,null,false,null).statusCode(),q);
        assertEquals(0,discover("q="+encoded("😀".repeat(100))).get("total").asInt());
        assertEquals(403,new Client().send("POST","/teams",Map.of(),false,null).statusCode());
        assertEquals(401,new Client().send("GET","/me/teams",null,false,null).statusCode());
        assertEquals(1,discover("").get("total").asInt());
    }

    @Test void positionSearchReadsOnlyApprovedPositionTitlesAndKeepsDefaultCompatible()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();
        db.update("UPDATE team_submission_positions SET title='合成算法岗位' WHERE submission_id=?",a.id());
        db.update("UPDATE team_positions SET title='私有岗位暗号' WHERE team_id=?",a.team());
        assertEquals(Set.of(a.team()),discoveredIds(discover("positionQ="+encoded(" 算法 "))));
        assertEquals(Set.of(a.team()),discoveredIds(search("positionQ="+encoded("算法"))));
        assertEquals(0,discover("positionQ="+encoded("私有岗位暗号")).get("total").asInt());
        assertEquals(Set.of(a.team(),b.team()),discoveredIds(discover("")));
        assertEquals(1,publicList(1,20).get("total").asInt());
    }
    @Test void positionSearchIsLiteralAndRejectsMalformedValuesOnBothLists()throws Exception {
        var a=approvedRecruitment();
        db.update("UPDATE team_submission_positions SET title='合成100%_!岗位' WHERE submission_id=?",a.id());
        for(String term:List.of("%","_","!","%_!"))assertEquals(Set.of(a.team()),discoveredIds(discover("positionQ="+encoded(term))));
        assertEquals(0,discover("positionQ="+encoded("' OR 1=1 --")).get("total").asInt());
        for(String query:List.of("positionQ=","positionQ=%20","positionQ=%0Ahi","positionQ=a&positionQ=b","positionQ="+encoded("长".repeat(101)))) {
            assertEquals(400,new Client().send("GET","/teams?"+query,null,false,null).statusCode());
            assertEquals(400,new Client().send("GET","/competitions/"+scope+"/teams?"+query,null,false,null).statusCode());
        }
        assertEquals(0,discover("positionQ="+encoded("😀".repeat(100))).get("total").asInt());
        assertEquals(400,new Client().send("GET","/teams/"+a.team()+"?positionQ=DEV",null,false,null).statusCode());
    }
    @Test void positionSearchCombinesFiltersBeforePagingAcrossSources()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();approvedElsewhere();
        for(var team:List.of(a,b))db.update("UPDATE team_submission_positions SET title='合成设计岗位' WHERE submission_id=?",team.id());
        label(a,"合成组合","目标","OFFLINE");label(b,"合成组合","目标","ONLINE");
        String query="positionQ="+encoded("设计")+"&q="+encoded("组合");
        var second=discover(query+"&size=1&page=2");assertEquals(2,second.get("total").asInt());assertEquals(Set.of(a.team()),discoveredIds(second));
        var online=discover(query+"&cooperationMode=ONLINE");assertEquals(1,online.get("total").asInt());assertEquals(Set.of(b.team()),discoveredIds(online));
        var empty=discover(query+"&cooperationMode=ONLINE&page=2&size=1");assertEquals(1,empty.get("total").asInt());assertTrue(empty.get("items").isEmpty());
    }
    @Test void positionSearchCannotExposePendingArchivedOrExpiredRecruitment()throws Exception {
        var visible=approvedRecruitment();var pending=submitted();
        String query="positionQ="+encoded("测试开发岗位");
        assertEquals(Set.of(visible.team()),discoveredIds(discover(query)));
        db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertEquals(0,discover(query).get("total").asInt());assertEquals(0,search(query).get("total").asInt());
        db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW),visible.id());
        assertEquals(0,discover(query).get("total").asInt());assertEquals("PENDING",state(pending.id()));
    }
    @Test void positionSearchKeepsMinimalSummaryAndDoesNotChangeBusinessState()throws Exception {
        var a=approvedRecruitment();long receipts=db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class);
        for(int i=0;i<2;i++){
            var page=discover("positionQ="+encoded("开发"));assertEquals(1,page.get("total").asInt());
            assertEquals(publicDetail(a.team()).get("team"),page.get("items").get(0));
        }
        assertEquals(receipts,db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class));
        assertEquals(2,audits(a.id()));assertEquals(1,approvalNotices(a.owner.user,a.id()));
        assertEquals(4,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,a.team()));
    }
    long javaSkill(){return db.queryForObject("SELECT id FROM skills WHERE code='JAVA'",Long.class);}
    @Test void skillSearchReadsApprovedRequirementsNotPrivatePositionSkills()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();long skill=javaSkill();
        db.update("DELETE FROM team_submission_skills WHERE submission_id=?",b.id());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id=? AND s.skill_id=?",Integer.class,b.team(),skill));
        var result=discover("skillId="+skill);assertEquals(1,result.get("total").asInt());assertEquals(Set.of(a.team()),discoveredIds(result));
        assertEquals(Set.of(a.team()),discoveredIds(search("skillId="+skill)));
        assertEquals(Set.of(a.team(),b.team()),discoveredIds(discover("")));
        assertEquals(publicDetail(a.team()).get("team"),result.get("items").get(0));
    }
    @Test void skillAndPositionTitleMustMatchTheSameApprovedPositionWithoutDuplicateTeams()throws Exception {
        var a=approvedRecruitment();long skill=javaSkill();
        db.update("UPDATE team_submission_positions SET title='开发',target_count=2 WHERE submission_id=?",a.id());
        long design=insert("INSERT INTO team_positions(team_id,code,title,target_count) VALUES(?,'DESIGN','合成设计',1)",a.team());
        db.update("INSERT INTO team_submission_positions(submission_id,team_id,position_id,code,title,target_count) VALUES(?,?,?,'DESIGN','设计',1)",a.id(),a.team(),design);
        assertEquals(0,discover("positionQ="+encoded("设计")+"&skillId="+skill).get("total").asInt());
        assertEquals(1,discover("positionQ="+encoded("开发")+"&skillId="+skill).get("total").asInt());
        db.update("INSERT INTO team_submission_skills(submission_id,position_id,skill_id,skill_name,skill_domain,required_level,importance,hard_required) VALUES(?,?,?,'Java','TECHNOLOGY',3,2,TRUE)",a.id(),design,skill);
        var matched=discover("skillId="+skill);assertEquals(1,matched.get("total").asInt());assertEquals(Set.of(a.team()),discoveredIds(matched));
        assertEquals(1,discover("positionQ="+encoded("设计")+"&skillId="+skill).get("total").asInt());
    }
    @Test void skillFilterCombinesBeforePaginationAndCountAcrossSources()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();var c=approvedElsewhere();long skill=javaSkill();
        db.update("DELETE FROM team_submission_skills WHERE submission_id=?",b.id());
        label(a,"合成组合","目标","ONLINE");label(c,"合成组合","目标","OFFLINE");
        String query="skillId="+skill+"&q="+encoded("组合");
        var second=discover(query+"&size=1&page=2");assertEquals(2,second.get("total").asInt());assertEquals(Set.of(a.team()),discoveredIds(second));
        assertEquals(Set.of(c.team()),discoveredIds(discover(query+"&cooperationMode=OFFLINE")));
        var empty=discover(query+"&size=1&page=3");assertEquals(2,empty.get("total").asInt());assertTrue(empty.get("items").isEmpty());
    }
    @Test void skillQueriesRejectMalformedIdentifiersAndUnknownValidIdIsEmpty()throws Exception {
        var a=approvedRecruitment();
        for(String value:List.of("","0","-1","01","1.5","abc","9223372036854775808","1&skillId=2","%20","1%20","%27OR%201=1")) {
            assertEquals(400,new Client().send("GET","/teams?skillId="+value,null,false,null).statusCode(),value);
            assertEquals(400,new Client().send("GET","/competitions/"+scope+"/teams?skillId="+value,null,false,null).statusCode(),value);
        }
        assertEquals(0,discover("skillId=9223372036854775807").get("total").asInt());
        assertEquals(400,new Client().send("GET","/teams/"+a.team()+"?skillId="+javaSkill(),null,false,null).statusCode());
    }
    @Test void skillFilterPreservesVisibilityAndReadOnlyBusinessState()throws Exception {
        var a=approvedRecruitment();submitted();long skill=javaSkill();long receipts=db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class);
        assertEquals(Set.of(a.team()),discoveredIds(discover("skillId="+skill)));
        try{db.update("UPDATE skills SET enabled=FALSE WHERE id=?",skill);assertEquals(0,discover("skillId="+skill).get("total").asInt());}
        finally{db.update("UPDATE skills SET enabled=TRUE WHERE id=?",skill);}
        db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertEquals(0,discover("skillId="+skill).get("total").asInt());assertEquals(0,search("skillId="+skill).get("total").asInt());
        assertEquals(receipts,db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class));
        assertEquals(2,audits(a.id()));assertEquals(1,approvalNotices(a.owner.user,a.id()));
        assertEquals(4,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,a.team()));
    }
    @Test void vacancyFilterCountsCaptainAndUsesApprovedTargetsInsteadOfPrivateDraft()throws Exception {
        var a=approvedRecruitment();splitPositions(a,1);
        db.update("UPDATE team_positions SET target_count=3 WHERE team_id=? AND code='DEV'",a.team());
        assertEquals(discover(""),discover("vacancyOnly=false"));
        assertEquals(search(""),search("vacancyOnly=false"));
        assertEquals(Set.of(a.team()),discoveredIds(discover("vacancyOnly=true")));
        String query="positionQ="+encoded("测试开发岗位");
        assertEquals(1,discover(query).get("total").asInt());
        assertEquals(0,discover(query+"&vacancyOnly=true").get("total").asInt());
        assertEquals(0,search(query+"&vacancyOnly=true").get("total").asInt());
        assertEquals(1,search("positionQ="+encoded("合成设计岗位")+"&vacancyOnly=true").get("total").asInt());
    }
    @Test void vacancyTitleAndSkillMustMatchOneApprovedPositionWithoutDuplicateTeams()throws Exception {
        var a=approvedRecruitment();long design=splitPositions(a,1);long skill=javaSkill();
        String query="vacancyOnly=true&skillId="+skill;
        assertEquals(0,discover(query).get("total").asInt());
        assertEquals(1,discover("skillId="+skill).get("total").asInt());
        db.update("INSERT INTO team_submission_skills(submission_id,position_id,skill_id,skill_name,skill_domain,required_level,importance,hard_required) VALUES(?,?,?,'Java','TECHNOLOGY',3,2,TRUE)",a.id(),design,skill);
        assertEquals(Set.of(a.team()),discoveredIds(discover(query)));
        assertEquals(0,discover(query+"&positionQ="+encoded("测试开发岗位")).get("total").asInt());
        assertEquals(1,search(query+"&positionQ="+encoded("合成设计岗位")).get("total").asInt());
        db.update("UPDATE team_submission_positions SET target_count=2 WHERE submission_id=? AND code='DEV'",a.id());
        db.update("UPDATE team_submission_positions SET target_count=1 WHERE submission_id=? AND code='DESIGN'",a.id());
        assertEquals(1,discover(query).get("items").size());assertEquals(1,discover(query).get("total").asInt());
    }
    @Test void vacancyUsesActivePositionRelationsAndReleasesExitedHistory()throws Exception {
        var a=approvedRecruitment();long design=splitPositions(a,2);var member=account();
        long history=occupyPosition(a,member.user,design);
        String query="vacancyOnly=true&positionQ="+encoded("合成设计岗位");
        assertEquals(0,discover(query).get("total").asInt());
        assertEquals(1,discover("positionQ="+encoded("合成设计岗位")).get("total").asInt());
        assertEquals(2,publicDetail(a.team()).get("team").get("memberCount").asInt());
        db.update("DELETE FROM active_memberships WHERE membership_id=?",history);
        db.update("UPDATE team_memberships SET left_at=?,end_action='EXITED',end_reason='合成退出历史' WHERE id=?",Timestamp.from(NOW),history);
        assertEquals(Set.of(a.team()),discoveredIds(discover(query)));assertEquals(1,search(query).get("total").asInt());
        occupyPosition(a,member.user,design);
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM team_memberships WHERE team_id=? AND user_id=?",Integer.class,a.team(),member.user));
        assertEquals(0,discover(query).get("total").asInt());assertEquals(0,search(query).get("total").asInt());
    }
    @Test void vacancyFiltersBeforePagingAndCountsAcrossDifferentSources()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();var c=approvedElsewhere();
        splitPositions(a,1);splitPositions(c,2);
        for(var team:List.of(a,b,c))db.update("UPDATE team_recruitment_submissions SET name='合成空缺组合' WHERE id=?",team.id());
        db.update("UPDATE team_recruitment_submissions SET cooperation_mode='OFFLINE',city_text='合成测试城市' WHERE id=?",c.id());
        String query="vacancyOnly=true&positionQ="+encoded("开发")+"&skillId="+javaSkill()+"&q="+encoded("空缺组合");
        var first=discover(query+"&size=1");assertEquals(2,first.get("total").asInt());assertEquals(Set.of(c.team()),discoveredIds(first));
        assertEquals(Set.of(b.team()),discoveredIds(discover(query+"&size=1&page=2")));
        var empty=discover(query+"&size=1&page=3");assertEquals(2,empty.get("total").asInt());assertTrue(empty.get("items").isEmpty());
        assertEquals(Set.of(c.team()),discoveredIds(discover(query+"&cooperationMode=OFFLINE&sort=DEADLINE_ASC")));
        assertEquals(0,search(query).get("total").asInt());
    }
    @Test void vacancyQueriesRequireOneExactBooleanAndCannotExpandDetailOrIdentity()throws Exception {
        var a=approvedRecruitment();
        for(String value:List.of("","%20","TRUE","False","1","0","yes","true%20","%20false","true&vacancyOnly=false","true%0A","%27OR%201=1")) {
            String query="vacancyOnly="+value;
            assertEquals(400,new Client().send("GET","/teams?"+query,null,false,null).statusCode(),value);
            assertEquals(400,new Client().send("GET","/competitions/"+scope+"/teams?"+query,null,false,null).statusCode(),value);
        }
        assertEquals(1,discover("vacancyOnly=true").get("total").asInt());
        assertEquals(400,new Client().send("GET","/teams/"+a.team()+"?vacancyOnly=true",null,false,null).statusCode());
        assertEquals(400,new Client().send("GET","/teams?vacancyOnly=true&actorId="+a.owner.user,null,false,null).statusCode());
    }
    @Test void vacancyReadsKeepVisibilityMinimalProjectionAndBusinessStateUnchanged()throws Exception {
        var a=approvedRecruitment();var pending=submitted();long receipts=db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class);
        long members=db.queryForObject("SELECT COUNT(*) FROM team_memberships",Long.class);
        var original=discover("").get("items").get(0);
        var response=new Client().send("GET","/teams?vacancyOnly=true",null,false,null);
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertEquals(original,data(response).get("items").get(0));
        db.update("UPDATE teams SET recruitment_status='CLOSED' WHERE id=?",a.team());
        assertEquals(0,discover("vacancyOnly=true").get("total").asInt());
        db.update("UPDATE teams SET recruitment_status='OPEN' WHERE id=?",a.team());
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW),a.id());
        assertEquals(0,discover("vacancyOnly=true").get("total").asInt());
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusSeconds(1800)),a.id());
        db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);
        assertEquals(0,discover("vacancyOnly=true").get("total").asInt());assertEquals(0,search("vacancyOnly=true").get("total").asInt());
        assertEquals("PENDING",state(pending.id()));assertEquals(receipts,db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class));
        assertEquals(members,db.queryForObject("SELECT COUNT(*) FROM team_memberships",Long.class));
        assertEquals(2,audits(a.id()));assertEquals(1,approvalNotices(a.owner.user,a.id()));
        assertEquals(4,db.queryForObject("SELECT version FROM teams WHERE id=?",Integer.class,a.team()));
    }
    // Synthetic approved snapshots isolate query behavior; these are not real source verification.
    long splitPositions(Submitted team,int devTarget) {
        db.update("UPDATE team_submission_positions SET target_count=? WHERE submission_id=? AND code='DEV'",devTarget,team.id());
        long design=insert("INSERT INTO team_positions(team_id,code,title,target_count) VALUES(?,'DESIGN','合成设计岗位',?)",team.team(),3-devTarget);
        db.update("INSERT INTO team_submission_positions(submission_id,team_id,position_id,code,title,target_count) VALUES(?,?,?,'DESIGN','合成设计岗位',?)",team.id(),team.team(),design,3-devTarget);
        return design;
    }
    long occupyPosition(Submitted team,long user,long position) {
        long teamScope=db.queryForObject("SELECT scope_id FROM teams WHERE id=?",Long.class,team.team());
        long history=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,position_id,role_snapshot,joined_at) VALUES(?,?,?,?,'MEMBER',?)",team.team(),teamScope,user,position,Timestamp.from(NOW.minusSeconds(60)));
        db.update("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) VALUES(?,?,?,?)",teamScope,user,team.team(),history);
        return history;
    }
    @Test void categorySearchUsesApprovedSourceNotPrivateCurrentDraftOrSkillDomain()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();
        long sourceOwner=db.queryForObject("SELECT owner_user_id FROM competition_scopes WHERE id=?",Long.class,scope);
        long draft=insert("INSERT INTO competition_revisions(scope_id,revision_no,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status) VALUES(?,2,?,'私有分类草稿','ARTS','TEAM',2,5,'ONLINE','Asia/Shanghai','DRAFT')",scope,sourceOwner);
        db.update("UPDATE competition_scopes SET current_revision_id=? WHERE id=?",draft,scope);
        assertEquals(Set.of(a.team()),discoveredIds(discover("categoryCode=TECHNOLOGY")));
        assertEquals(Set.of(b.team()),discoveredIds(discover("categoryCode=ARTS&skillId="+javaSkill())));
        assertEquals(Set.of(a.team()),discoveredIds(search("categoryCode=TECHNOLOGY")));
        assertEquals(0,search("categoryCode=ARTS").get("total").asInt());
        assertEquals(Set.of(a.team(),b.team()),discoveredIds(discover("")));
    }
    @Test void categoryCombinesWithPositionSkillVacancyAndModeBeforePaging()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();var c=approvedElsewhere();
        for(var s:List.of(a,b,c))db.update("UPDATE team_recruitment_submissions SET name='合成分类组合' WHERE id=?",s.id());
        db.update("UPDATE team_recruitment_submissions SET cooperation_mode='OFFLINE',city_text='合成城市' WHERE id=?",c.id());
        String query="categoryCode=ARTS&q="+encoded("分类组合")+"&positionQ="+encoded("开发")+"&skillId="+javaSkill()+"&vacancyOnly=true";
        var first=discover(query+"&size=1");assertEquals(2,first.get("total").asInt());assertEquals(Set.of(c.team()),discoveredIds(first));
        assertEquals(Set.of(b.team()),discoveredIds(discover(query+"&size=1&page=2")));
        var empty=discover(query+"&size=1&page=3");assertEquals(2,empty.get("total").asInt());assertTrue(empty.get("items").isEmpty());
        assertEquals(Set.of(c.team()),discoveredIds(discover(query+"&cooperationMode=OFFLINE&sort=DEADLINE_ASC")));
        assertEquals(0,search(query).get("total").asInt());
    }
    @Test void categoryRejectsInvalidRepeatedUnknownAndNonListParameters()throws Exception {
        var a=approvedRecruitment();
        for(String value:List.of("","%20","arts","ARTS%20","%20ARTS","UNKNOWN_CATEGORY","ARTS&categoryCode=TECHNOLOGY","%27OR%201=1","A".repeat(33))) {
            for(String path:List.of("/teams","/competitions/"+scope+"/teams")) {
                var result=new Client().send("GET",path+"?categoryCode="+value,null,false,null);
                assertEquals(400,result.statusCode(),value);assertEquals("INVALID_REQUEST",json.readTree(result.body()).get("code").asText());
            }
        }
        assertEquals(400,new Client().send("GET","/teams/"+a.team()+"?categoryCode=TECHNOLOGY",null,false,null).statusCode());
        for(String code:db.queryForList("SELECT code FROM categories WHERE enabled=TRUE",String.class))assertEquals(200,new Client().send("GET","/teams?categoryCode="+code,null,false,null).statusCode());
    }
    @Test void categoryDictionaryDisabledValuesAreRejectedAndRestored()throws Exception {
        approvedRecruitment();
        try {
            db.update("UPDATE categories SET enabled=FALSE WHERE code='TECHNOLOGY'");
            assertEquals(400,new Client().send("GET","/teams?categoryCode=TECHNOLOGY",null,false,null).statusCode());
            assertEquals(400,new Client().send("GET","/competitions/"+scope+"/teams?categoryCode=TECHNOLOGY",null,false,null).statusCode());
        } finally {db.update("UPDATE categories SET enabled=TRUE WHERE code='TECHNOLOGY'");}
        assertEquals(1,discover("categoryCode=TECHNOLOGY").get("total").asInt());
    }
    @Test void categoryPreservesVisibilityProjectionAndDoesNotWriteBusinessState()throws Exception {
        var a=approvedRecruitment();var b=approvedElsewhere();submitted();
        long receipts=db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class);
        var response=new Client().send("GET","/teams?categoryCode=TECHNOLOGY",null,false,null);
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertEquals(publicDetail(a.team()).get("team"),data(response).get("items").get(0));
        db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);
        assertEquals(0,discover("categoryCode=TECHNOLOGY").get("total").asInt());assertEquals(0,search("categoryCode=TECHNOLOGY").get("total").asInt());
        assertEquals(Set.of(b.team()),discoveredIds(discover("categoryCode=ARTS")));
        assertEquals(receipts,db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class));
        assertEquals(2,audits(a.id()));assertEquals(1,approvalNotices(a.owner.user,a.id()));
    }
    Submitted approvedRecruitment() throws Exception {var s=submitted();var r=account("MODERATOR");claim(r,s.id,1,key());approve(r,s.id,key());return s;}
    JsonNode publicDetail(long team) throws Exception {return data(new Client().send("GET","/teams/"+team,null,false,null));}
    JsonNode publicList(int page,int size) throws Exception {return data(new Client().send("GET","/competitions/"+scope+"/teams?page="+page+"&size="+size,null,false,null));}
    void hidden(Submitted s) throws Exception {assertEquals(404,new Client().send("GET","/teams/"+s.team,null,false,null).statusCode());var page=publicList(1,20);assertEquals(0,page.get("total").asInt());assertTrue(page.get("items").isEmpty());
        var global=discover("size=50");assertEquals(0,global.get("total").asInt());assertTrue(global.get("items").isEmpty());}
    Set<String> fields(JsonNode value){var names=new HashSet<String>();value.properties().forEach(e->names.add(e.getKey()));return names;}

    @Test void captainPreviewReadsOneSavedVersionWithoutPublishingOrImpersonatingTheCaptain() throws Exception {
        var draft = prepareDraft();
        String path = "/me/teams/" + draft.team + "/recruitment-draft/preview";
        long receipts = db.queryForObject("SELECT COUNT(*) FROM business_idempotency", Long.class);
        assertEquals(401,new Client().send("GET",path,null,false,null).statusCode());
        assertEquals(404,account("ADMIN").send("GET",path,null,false,null).statusCode());
        assertEquals(404,account().send("GET",path,null,false,null).statusCode());
        assertEquals(400,draft.owner.send("GET",path+"?actor=1",null,false,null).statusCode());
        var response=draft.owner.send("GET",path,null,false,null);
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        var preview=data(response);
        assertEquals("DRAFT",preview.at("/team/reviewStatus").asText());
        assertEquals(2,preview.at("/team/version").asInt());
        assertEquals(draft.team,preview.at("/team/id").asLong());
        assertEquals("DEV",preview.get("captainPositionCode").asText());
        assertEquals("测试开发岗位",preview.at("/positions/0/title").asText());
        assertTrue(preview.at("/positions/0/skills/0/hardRequired").asBoolean());
        assertEquals("UNKNOWN",preview.at("/positions/0/timeRequirement/syncMode").asText());
        assertTrue(preview.get("omittedPositionCodes").isEmpty());
        assertFalse(preview.has("submittedVersion"));
        assertEquals(preview,data(draft.owner.send("GET",path,null,false,null)));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_recruitment_submissions WHERE team_id=?",Integer.class,draft.team));
        assertEquals(receipts,db.queryForObject("SELECT COUNT(*) FROM business_idempotency", Long.class));
        assertEquals(404,new Client().send("GET","/teams/"+draft.team,null,false,null).statusCode());

        String base="/me/teams/"+draft.team+"/recruitment-submissions";
        var body=Map.of("expectedVersion",2,"eligibilityAcknowledged",true);
        var id=data(draft.owner.send("POST",base,body,true,key())).get("id").asLong();
        assertEquals(409,draft.owner.send("POST",base,body,true,key()).statusCode());
        var snapshot=data(draft.owner.send("GET",base+"/"+id,null,false,null));
        for(String field:List.of("matching","schedule","cooperationMode","captainPositionCode"))
            assertEquals(snapshot.get(field),preview.get(field),field);
        for(String field:List.of("code","title","targetCount","skills","locationRequirement",
                "timeRequirement","cooperationRequirement","experienceRequirement"))
            assertEquals(snapshot.at("/positions/0/"+field),preview.at("/positions/0/"+field),field);
    }

    record Prepared(Client owner, long team) {}
    Prepared prepareDraft(String... roles) throws Exception {
        var c=account(roles);
        var content=Map.of("expectedCompetitionRevisionId",revision,"name","自动化招募审核团队（非真实）","goal","测试目标（非真实招募）",
            "capacity",3,"recruitmentDeadline",NOW.plusSeconds(1800).toString(),"eligibilityAcknowledged",true);
        long team=data(c.send("POST","/competitions/"+scope+"/teams",content,true,key())).get("id").asLong();
        long skill=db.queryForObject("SELECT id FROM skills WHERE code='JAVA'",Long.class);
        data(c.send("PUT","/me/teams/"+team+"/recruitment-draft",Map.of("expectedVersion",1,"content",content,
            "cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(Map.of("code","DEV","title","测试开发岗位","targetCount",3,
                "skills",List.of(Map.of("skillId",skill,"requiredLevel",3,"importance",2,"hardRequired",true))))),true,key()));
        return new Prepared(c,team);
    }

    Submitted submitted(String... roles) throws Exception {
        var draft = prepareDraft(roles);
        var c = draft.owner;
        long team = draft.team;
        long id=data(c.send("POST","/me/teams/"+team+"/recruitment-submissions",Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key())).get("id").asLong();
        return new Submitted(c,team,id);
    }
    JsonNode find(Client c,long id) throws Exception {
        for(var item:data(c.send("GET",ROOT+"?size=50",null,false,null)).get("items")) if(item.get("id").asLong()==id) return item;
        return null;
    }
    JsonNode claim(Client c,long id,long version,String key) throws Exception { return data(c.send("POST",ROOT+"/"+id+"/claim",Map.of("expectedVersion",version),true,key)); }
    String ownerRoot(Submitted s) { return "/me/teams/"+s.team+"/recruitment-submissions"; }
    void withdraw(Submitted s) throws Exception { data(s.owner.send("POST",ownerRoot(s)+"/"+s.id+"/withdraw",Map.of("expectedVersion",3,"reason","测试撤回"),true,key())); }
    void dissolve(Submitted s) throws Exception { data(s.owner.send("POST","/me/teams/"+s.team+"/dissolve",Map.of("expectedVersion",3,"reason","测试解散"),true,key())); }
    String state(long id) { return db.queryForObject("SELECT state FROM team_recruitment_submissions WHERE id=?",String.class,id); }
    int version(long id) { return db.queryForObject("SELECT review_version FROM team_recruitment_submissions WHERE id=?",Integer.class,id); }
    int audits(long id) { return db.queryForObject("SELECT COUNT(*) FROM team_recruitment_review_events WHERE submission_id=?",Integer.class,id); }
    int notices(long actor,long id) { return db.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND event_key=?",Integer.class,actor,"recruitment-assignment:"+id); }
    List<Integer> race(Callable<Integer> a,Callable<Integer> b) throws Exception {
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try { var x=pool.submit(()->{start.await();return a.call();});var y=pool.submit(()->{start.await();return b.call();});start.countDown();return List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS)); }
        finally { pool.shutdownNow(); }
    }
    String key() { return UUID.randomUUID().toString(); }
    class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        String csrf; long user;
        HttpResponse<String> send(String method,String path,Object body,boolean token,String key) throws Exception {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(20));
            if(token && csrf!=null)request.header("X-CSRF-TOKEN",csrf);if(key!=null)request.header("Idempotency-Key",key);
            if(body!=null)request.header("Content-Type","application/json");
            return http.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        void token() throws Exception { csrf=data(send("GET","/auth/csrf",null,false,null)).get("token").asText(); }
    }
    JsonNode data(HttpResponse<String> response) { assertTrue(response.statusCode()==200 || response.statusCode()==201,response.body());return json.readTree(response.body()).get("data"); }
    Client account(String... roles) throws Exception {
        var c=new Client();c.token();String email="recruitment-review-"+key()+"@example.invalid";
        c.user=data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化审核演示","ageBand","ADULT"),true,null)).get("id").asLong();users.add(c.user);
        for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);
        data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true,null));c.token();return c;
    }
    long insert(String sql,Object... args) {
        var holder=new GeneratedKeyHolder();db.update(c->{var statement=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)statement.setObject(i+1,args[i]);return statement;},holder);return holder.getKey().longValue();
    }
    @BeforeEach void fixture() throws Exception {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));
        assertTrue(db.queryForObject("SELECT VERSION()",String.class).startsWith("8."));
        when(clock.instant()).thenReturn(NOW);when(clock.millis()).thenReturn(NOW.toEpochMilli());when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        var owner=account();
        series=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,?,'自动化夹具，非主办方')",owner.user,"招募审核测试-"+key());
        event=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'test','非真实届次')",series,owner.user);
        scope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,owner.user);
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化赛事（非真实）','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,owner.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);
    }
    @AfterEach void cleanup() {
        var sources=new ArrayList<>(extraSources);if(scope!=0)sources.add(new Source(series,event,scope,revision));
        for(var source:sources) {
            long scope=source.scope();
            db.update("UPDATE teams SET approved_submission_id=NULL WHERE scope_id=?",scope);
            String teams="SELECT id FROM teams WHERE scope_id="+scope;
            db.update("DELETE FROM notifications WHERE scope_id=?",scope);
            db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions r ON r.id=e.submission_id WHERE r.scope_id=?",scope);
            db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.scope_id=?",scope);
            db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_recruitment_submissions WHERE scope_id=?",scope);
            db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);
            db.update("DELETE FROM team_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_draft_events WHERE team_id IN ("+teams+")");
            db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+teams+")");db.update("DELETE FROM team_positions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_revisions WHERE team_id IN ("+teams+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
            db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);
            db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);db.update("DELETE FROM competition_scopes WHERE id=?",scope);
            db.update("DELETE FROM competition_events WHERE id=?",source.event());db.update("DELETE FROM competition_series WHERE id=?",source.series());
        }
        for(long user:users) {
            db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);
            db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);
        }
    }
}
