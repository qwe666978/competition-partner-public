package com.competitionpartner;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class CooperationPreparationApiIT extends CooperationWindowApiTestSupport {
    private String path(Fixture f){return url(f,f.b().user)+"/preparation-check";}
    private String state(Fixture f)throws Exception{return data(f.a().send("GET",path(f),null,null,false),200).get("state").asText();}
    @Test void openApiDocumentsGetOnlyAndTwoFieldSchema()throws Exception{
        var response=java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());var docs=json.readTree(response.body());
        var path=docs.get("paths").get("/api/v1/me/teams/{team}/cooperation-windows/{target}/preparation-check");
        assertTrue(path.has("get"));assertFalse(path.has("post"));
        var properties=docs.get("components").get("schemas").get("CooperationWindowPreparationCheck").get("properties");
        assertEquals(Set.of("state","policyVersion"),properties.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
    }
    @Test void checkIsMinimalAndNeverPreparesOrLocksTeam()throws Exception{
        var f=fixture();var r=data(f.a().send("GET",path(f),null,null,false),200);
        assertEquals(Set.of("state","policyVersion"),r.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals("READY_TO_PREPARE",r.get("state").asText());assertEquals("P10_V1",r.get("policyVersion").asText());
        assertEquals(0,count(f));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='REVIEW_WINDOW_PREPARE'",Integer.class,f.a().user));
        verify(windows,never()).lockTeam(anyLong());verify(windows,never()).insert(any());verify(windows,never()).remember(anyLong(),anyLong(),anyString(),anyString(),anyString());
        assertTrue(f.a().send("HEAD",path(f),null,null,false).body().isEmpty());
    }
    @Test void insufficientAndOngoingAreExplanationsWithoutWrites()throws Exception{
        var f=fixture();db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",Timestamp.from(f.end().minus(Duration.ofHours(1))),f.source().team());
        assertEquals("INSUFFICIENT_OVERLAP",state(f));
        db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",Timestamp.from(f.start()),f.source().team());
        db.update("UPDATE competition_revisions SET ends_at=NULL WHERE id=?",f.source().revision());
        assertEquals("COOPERATION_NOT_ENDED",state(f));assertEquals(0,count(f));
    }
    @Test void endpointOnlyContactAndFutureMembershipDoNotCount()throws Exception{
        var f=fixture();db.update("UPDATE team_memberships SET left_at=?,end_action='EXITED',end_reason='合成离队' WHERE id=?",Timestamp.from(f.end()),f.source().membership());
        db.update("UPDATE team_memberships SET joined_at=? WHERE id=?",Timestamp.from(f.end()),f.second());
        assertEquals("INSUFFICIENT_OVERLAP",state(f));
        db.update("UPDATE team_memberships SET joined_at=UTC_TIMESTAMP(6)+INTERVAL 1 DAY WHERE id=?",f.second());
        assertEquals("INSUFFICIENT_OVERLAP",state(f));
    }
    @Test void exact168HoursQualifiesButOneMicrosecondLessDoesNot()throws Exception{
        var f=fixture();var start=f.end().minus(Duration.ofHours(168));
        db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",Timestamp.from(start),f.source().team());
        assertEquals("READY_TO_PREPARE",state(f));
        db.update("UPDATE team_memberships SET joined_at=? WHERE id=?",Timestamp.from(start.plusNanos(1000)),f.second());
        assertEquals("INSUFFICIENT_OVERLAP",state(f));assertEquals(0,count(f));
    }
    @Test void coolingAndExpiredMayPrepareHistoryButDoNotClaimScoringEligibility()throws Exception{
        var f=fixture();db.update("UPDATE competition_revisions SET ends_at=UTC_TIMESTAMP(6)-INTERVAL 1 DAY WHERE id=?",f.source().revision());
        assertEquals("READY_TO_PREPARE",state(f));
        db.update("UPDATE team_memberships SET joined_at=UTC_TIMESTAMP(6)-INTERVAL 60 DAY WHERE team_id=?",f.source().team());
        db.update("UPDATE competition_revisions SET ends_at=UTC_TIMESTAMP(6)-INTERVAL 35 DAY WHERE id=?",f.source().revision());
        assertEquals("READY_TO_PREPARE",state(f));assertEquals(0,count(f));
    }
    @Test void sourceUnavailableAndBoundSourceNotLatestAreHandled()throws Exception{
        var f=fixture();db.update("UPDATE competition_revisions SET review_status='DRAFT' WHERE id=?",f.source().revision());
        assertEquals("SOURCE_UNAVAILABLE",state(f));
        long newer=insert("INSERT INTO competition_revisions(scope_id,revision_no,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status) VALUES(?,2,?,'合成新版','TECHNOLOGY','TEAM',2,5,'ONLINE','UTC','APPROVED')",f.source().scope(),f.a().user);
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",newer,newer,f.source().scope());
        assertEquals("SOURCE_UNAVAILABLE",state(f));
        db.update("UPDATE teams SET working_revision_id=? WHERE id=?",newer,f.source().team());
        assertEquals("COOPERATION_NOT_ENDED",state(f));
    }
    @Test void hintDoesNotBindSourceAndPostRechecksChangedFacts()throws Exception{
        var f=fixture();assertEquals("READY_TO_PREPARE",state(f));
        db.update("UPDATE competition_revisions SET ends_at=NULL WHERE id=?",f.source().revision());
        assertEquals(409,f.a().send("POST",url(f,f.b().user),body(),key(),true).statusCode());assertEquals(0,count(f));
        assertEquals("COOPERATION_NOT_ENDED",state(f));
    }
    @Test void existingWindowWinsWithoutRecalculatingChangedSources()throws Exception{
        var f=fixture();data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);
        db.update("UPDATE competition_revisions SET review_status='DRAFT',ends_at=NULL WHERE id=?",f.source().revision());
        assertEquals("ALREADY_PREPARED",state(f));assertEquals(1,count(f));verify(windows,never()).readTeam(anyLong());
    }
    @Test void archiveBlockAndDepartureDoNotRemoveHistoricalCheck()throws Exception{
        var f=fixture();db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",f.source().scope());
        db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,UTC_TIMESTAMP(6))",f.a().user,f.b().user);
        db.update("UPDATE team_memberships SET left_at=?,end_action='EXITED',end_reason='合成离队' WHERE id=?",Timestamp.from(f.end()),f.second());
        assertEquals("READY_TO_PREPARE",data(f.b().send("GET",url(f,f.a().user)+"/preparation-check",null,null,false),200).get("state").asText());assertEquals(0,count(f));
    }
    @Test void outsiderAdminGuestDisabledAndSelfCannotInspect()throws Exception{
        var f=fixture();var c=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",c.user);
        data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
        assertEquals(404,c.send("GET",path(f),null,null,false).statusCode());
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET",path(f),null,null,false).statusCode());
        assertEquals(400,f.a().send("GET",url(f,f.a().user)+"/preparation-check",null,null,false).statusCode());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.a().user);assertEquals(401,f.a().send("GET",path(f),null,null,false).statusCode());
    }
    @Test void queryIdentityOverflowAndMissingTargetAreRejected()throws Exception{
        var f=fixture();assertEquals(400,f.a().send("GET",path(f)+"?actorId=1",null,null,false).statusCode());
        assertEquals(400,f.a().send("GET","/me/teams/9223372036854775808/cooperation-windows/1/preparation-check",null,null,false).statusCode());
        assertEquals(404,f.a().send("GET",url(f,Long.MAX_VALUE)+"/preparation-check",null,null,false).statusCode());assertEquals(0,count(f));
    }
    @Test void databaseFailureIsNotConvertedToMissingFactsOrReady()throws Exception{
        var f=fixture();doThrow(new IllegalStateException("synthetic read failure")).when(windows).readTeam(f.source().team());
        assertEquals(500,f.a().send("GET",path(f),null,null,false).statusCode());assertEquals(0,count(f));
    }
}
