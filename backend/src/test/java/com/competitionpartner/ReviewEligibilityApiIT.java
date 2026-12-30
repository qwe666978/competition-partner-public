package com.competitionpartner;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewEligibilityApiIT extends CooperationWindowApiTestSupport {
    @AfterEach void removeReviews(){for(var s:sources){db.update("DELETE FROM review_scores WHERE team_id=?",s.team());db.update("DELETE FROM collaboration_reviews WHERE team_id=?",s.team());}}
    private String path(Fixture f){return "/me/teams/"+f.source().team()+"/reviews/"+f.b().user+"/eligibility";}
    private void prepare(Fixture f)throws Exception{data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);}
    private void review(Fixture f,long actor,long target){db.update("INSERT INTO collaboration_reviews(team_id,reviewer_id,reviewee_id,user_low_id,user_high_id,policy_version,submitted_at) VALUES(?,?,?,?,?,'P10_V1',UTC_TIMESTAMP(6))",f.source().team(),actor,target,Math.min(actor,target),Math.max(actor,target));}
    @Test void unpreparedReadIsMinimalReadOnlyAndNeverPrepares()throws Exception{
        var f=fixture();var r=data(f.a().send("GET",path(f),null,null,false),200);
        assertEquals("PREPARATION_REQUIRED",r.get("state").asText());assertFalse(r.get("submissionAvailable").asBoolean());assertTrue(r.get("opensAt").isNull());assertEquals(0,count(f));
        assertEquals(Set.of("state","policyVersion","submissionAvailable","terminationAt","opensAt","closesAt"),r.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        verify(windows,never()).lockTeam(anyLong());verify(windows,never()).insert(any());
    }
    @Test void fixedOpenWindowIsEligibleButSubmissionIsUnavailable()throws Exception{
        var f=fixture();prepare(f);var r=data(f.a().send("GET",path(f),null,null,false),200);
        assertEquals("ELIGIBLE",r.get("state").asText());assertFalse(r.get("submissionAvailable").asBoolean());assertEquals(f.end(),java.time.Instant.parse(r.get("terminationAt").asText()));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM collaboration_reviews WHERE team_id=?",Integer.class,f.source().team()));
        assertEquals(405,f.a().send("POST",path(f),Map.of(),key(),true).statusCode());
    }
    @Test void reverseReviewDoesNotLeakOrBlockOwnDirection()throws Exception{
        var f=fixture();prepare(f);review(f,f.b().user,f.a().user);
        assertEquals("ELIGIBLE",data(f.a().send("GET",path(f),null,null,false),200).get("state").asText());
        review(f,f.a().user,f.b().user);var r=data(f.a().send("GET",path(f),null,null,false),200);assertEquals("ALREADY_REVIEWED",r.get("state").asText());assertFalse(r.has("scores"));
    }
    @Test void coolingAndExpiredReadStoredDates()throws Exception{
        var f=fixture();db.update("UPDATE competition_revisions SET ends_at=UTC_TIMESTAMP(6)-INTERVAL 1 DAY WHERE id=?",f.source().revision());prepare(f);
        assertEquals("COOLING_OFF",data(f.a().send("GET",path(f),null,null,false),200).get("state").asText());
        var g=fixture();db.update("UPDATE team_memberships SET joined_at=UTC_TIMESTAMP(6)-INTERVAL 60 DAY WHERE team_id=?",g.source().team());db.update("UPDATE competition_revisions SET ends_at=UTC_TIMESTAMP(6)-INTERVAL 35 DAY WHERE id=?",g.source().revision());prepare(g);
        assertEquals("WINDOW_EXPIRED",data(g.a().send("GET",path(g),null,null,false),200).get("state").asText());
    }
    @Test void sourceChangesArchiveBlockAndDepartureDoNotResetFixedWindow()throws Exception{
        var f=fixture();prepare(f);db.update("UPDATE competition_revisions SET ends_at=NULL,review_status='DRAFT' WHERE id=?",f.source().revision());db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",f.source().scope());
        db.update("INSERT INTO user_blocks VALUES(?,?,UTC_TIMESTAMP(6))",f.a().user,f.b().user);
        db.update("UPDATE team_memberships SET left_at=UTC_TIMESTAMP(6),end_action='EXITED',end_reason='合成离队' WHERE id=?",f.second());
        assertEquals("ELIGIBLE",data(f.a().send("GET",path(f),null,null,false),200).get("state").asText());
    }
    @Test void unrelatedAdministratorGuestAndDisabledActorAreDenied()throws Exception{
        var f=fixture();var c=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",c.user);data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
        assertEquals(404,c.send("GET",path(f),null,null,false).statusCode());var guest=new Client();guest.token();assertEquals(401,guest.send("GET",path(f),null,null,false).statusCode());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.a().user);assertEquals(401,f.a().send("GET",path(f),null,null,false).statusCode());
    }
    @Test void selfQueriesSpoofingAndOverflowAreRejected()throws Exception{
        var f=fixture();assertEquals(400,f.a().send("GET",path(f)+"?actorId=1",null,null,false).statusCode());
        assertEquals(400,f.a().send("GET","/me/teams/"+f.source().team()+"/reviews/"+f.a().user+"/eligibility",null,null,false).statusCode());
        assertEquals(400,f.a().send("GET","/me/teams/9223372036854775808/reviews/1/eligibility",null,null,false).statusCode());
        assertEquals(404,f.a().send("GET","/me/teams/"+f.source().team()+"/reviews/9223372036854775807/eligibility",null,null,false).statusCode());
    }
    @Test void readFailuresRemainFailuresInsteadOfEligible()throws Exception{
        var f=fixture();doThrow(new IllegalStateException("synthetic read failure")).when(windows).read(f.source().team(),Math.min(f.a().user,f.b().user),Math.max(f.a().user,f.b().user));
        assertEquals(500,f.a().send("GET",path(f),null,null,false).statusCode());assertEquals(0,count(f));
    }
}
