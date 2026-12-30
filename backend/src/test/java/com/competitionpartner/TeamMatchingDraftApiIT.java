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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000"})
class TeamMatchingDraftApiIT {
    @Test void defaultsRemainUnknownAndReadsNeverInferTagsFromFreeText()throws Exception {
        var c=account();long team=prepared(c);db.update("UPDATE team_revisions SET goal='争取奖项和长期合作，非结构化声明' WHERE team_id=?",team);
        assertEquals(0,tags(c,team).get("goals").size());assertEquals(0,tags(c,team).get("cooperationPreferences").size());
        assertEquals(0,count("team_matching_draft_tags",team));assertEquals(2,data(c.send("GET",matching(team),null,false,null)).get("teamVersion").asLong());
    }
    @Test void savesCanonicalControlledSelectionsAndExplicitEmptyListsClearThem()throws Exception {
        var c=account();long team=prepared(c);var before=data(c.send("GET",recruitment(team),null,false,null));
        data(c.send("PUT",matching(team),matchingBody(2,List.of("LEARNING","AWARD"),List.of("ASYNC")),true,key()));
        assertEquals(List.of("AWARD","LEARNING"),json.convertValue(tags(c,team).get("goals"),List.class));assertEquals(3,count("team_matching_draft_tags",team));
        var after=data(c.send("GET",recruitment(team),null,false,null));assertEquals(before.get("positions"),after.get("positions"));assertEquals(before.get("team").get("goal"),after.get("team").get("goal"));
        data(c.send("PUT",matching(team),matchingBody(3,List.of(),List.of()),true,key()));assertEquals(0,count("team_matching_draft_tags",team));assertEquals(4,data(c.send("GET",matching(team),null,false,null)).get("teamVersion").asLong());
    }
    @Test void oldRecruitmentSavePreservesNewTagsAndUsesSharedTeamVersion()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()));
        var b=recruitmentBody();b.put("expectedVersion",2);assertEquals(409,c.send("PUT",recruitment(team),b,true,key()).statusCode());b.put("expectedVersion",3);data(c.send("PUT",recruitment(team),b,true,key()));
        assertEquals("AWARD",tags(c,team).get("goals").get(0).asText());assertEquals(4,data(c.send("GET",matching(team),null,false,null)).get("teamVersion").asLong());
    }
    @Test void duplicateUnknownMissingNullAndOversizedSelectionsAreRejectedAtomically()throws Exception {
        var c=account();long team=prepared(c);
        for(Object body:List.of(matchingBody(2,List.of("AWARD","AWARD"),List.of()),matchingBody(2,List.of("FAKE"),List.of()),matchingBody(2,List.of(),List.of("AWARD")),matchingBody(0,List.of(),List.of()),matchingBody(2,Collections.nCopies(5,"AWARD"),List.of()),Map.of("expectedVersion",2,"goals",List.of())))
            assertEquals(400,c.send("PUT",matching(team),body,true,key()).statusCode());
        var b=new LinkedHashMap<>(matchingBody(2,List.of(),List.of()));b.put("goals",null);assertEquals(400,c.send("PUT",matching(team),b,true,key()).statusCode());
        b=new LinkedHashMap<>(matchingBody(2,List.of(),List.of()));b.put("expectedVersion",2.5);assertEquals(400,c.send("PUT",matching(team),b,true,key()).statusCode());
        assertEquals(0,count("team_matching_draft_tags",team));assertEquals(2,data(c.send("GET",matching(team),null,false,null)).get("teamVersion").asLong());
    }
    @Test void guestOtherAdminAndActualMemberHaveNoCaptainBypass()throws Exception {
        var c=account();long team=prepared(c);var admin=account("ADMIN");var ordinary=account();member(ordinary,team);
        for(var other:List.of(admin,ordinary)) {assertEquals(404,other.send("GET",matching(team),null,false,null).statusCode());assertEquals(404,other.send("PUT",matching(team),matchingBody(2,List.of(),List.of()),true,key()).statusCode());}
        assertEquals(401,new Client().send("GET",matching(team),null,false,null).statusCode());assertEquals(403,c.send("PUT",matching(team),matchingBody(2,List.of(),List.of()),false,key()).statusCode());
    }
    @Test void identityOverridesQueryAliasesInvalidIdsAndMissingKeysAreRejected()throws Exception {
        var c=account();long team=prepared(c);var b=new LinkedHashMap<>(matchingBody(2,List.of(),List.of()));b.put("actorId",c.user);
        assertEquals(400,c.send("PUT",matching(team),b,true,key()).statusCode());assertEquals(400,c.send("GET",matching(team)+"?userId=1",null,false,null).statusCode());
        assertEquals(400,c.send("PUT",matching(team),matchingBody(2,List.of(),List.of()),true,null).statusCode());
        for(String id:List.of("0","-1","1.5","9223372036854775808"))assertEquals(400,c.send("GET","/me/teams/"+id+"/matching-draft",null,false,null).statusCode());
    }
    @Test void canonicalIdempotentReplayDoesNotDuplicateVersionEventsOrNotification()throws Exception {
        var c=account();long team=prepared(c);String k=key();var first=data(c.send("PUT",matching(team),matchingBody(2,List.of("AWARD","LEARNING"),List.of("ASYNC")),true,k));
        int events=count("team_draft_events",team);int notes=db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope);
        assertEquals(first,data(c.send("PUT",matching(team),matchingBody(2,List.of("LEARNING","AWARD"),List.of("ASYNC")),true,k)));
        assertEquals(events,count("team_draft_events",team));assertEquals(notes,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope));
        assertEquals(409,c.send("PUT",matching(team),matchingBody(2,List.of(),List.of()),true,k).statusCode());assertEquals(409,c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()).statusCode());
    }
    @Test void replayAfterSubmissionCannotReopenThePendingDraft()throws Exception {
        var c=account();long team=prepared(c);String k=key();var body=matchingBody(2,List.of("AWARD"),List.of());var first=data(c.send("PUT",matching(team),body,true,k));submitAt(c,team,3);
        assertEquals(first,data(c.send("PUT",matching(team),body,true,k)));assertEquals("PENDING",data(c.send("GET",matching(team),null,false,null)).get("reviewStatus").asText());
        assertEquals(409,c.send("PUT",matching(team),matchingBody(4,List.of(),List.of()),true,key()).statusCode());
    }
    @Test void concurrentSameKeyReplaysOneWrite()throws Exception {race(false);}
    @Test void concurrentDifferentKeysHaveOneWinner()throws Exception {race(true);}
    void race(boolean differentKeys)throws Exception {
        var c=account();long team=prepared(c);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);String firstKey=key(),secondKey=differentKeys?key():firstKey;
        try {var a=pool.submit(()->{start.await();return c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,firstKey).statusCode();});var b=pool.submit(()->{start.await();return c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,secondKey).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(differentKeys?List.of(200,409):List.of(200,200),codes);}
        finally{pool.shutdownNow();}
        assertEquals(3,data(c.send("GET",matching(team),null,false,null)).get("teamVersion").asLong());assertEquals(2,count("team_draft_events",team));assertEquals(1,count("team_matching_draft_tags",team));
    }
    @Test void concurrentOldRecruitmentSaveAndNewTagSaveShareTheSameVersion()throws Exception {
        var c=account();long team=prepared(c);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);var old=recruitmentBody();old.put("expectedVersion",2);
        try {var a=pool.submit(()->{start.await();return c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()).statusCode();});var b=pool.submit(()->{start.await();return c.send("PUT",recruitment(team),old,true,key()).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(3,data(c.send("GET",matching(team),null,false,null)).get("teamVersion").asLong());}
        finally{pool.shutdownNow();}
    }
    @Test void submissionCopiesTagsAndOnlyAssignedReviewerCanInspectThem()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of("ASYNC")),true,key()));long id=submitAt(c,team,3).get("id").asLong();
        assertEquals(tags(c,team),snapshot(c,team,id).get("matching"));var reviewer=account("MODERATOR");var other=account("MODERATOR");String route="/admin/team-recruitment-submissions/"+id;
        data(reviewer.send("POST",route+"/claim",Map.of("expectedVersion",1),true,key()));assertEquals(snapshot(c,team,id).get("matching"),data(reviewer.send("GET",route,null,false,null)).get("snapshot").get("matching"));assertEquals(404,other.send("GET",route,null,false,null).statusCode());
    }
    @Test void withdrawnSnapshotDoesNotReadLaterDraftOrNewSubmissionTags()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()));long old=submitAt(c,team,3).get("id").asLong();data(c.send("POST",submissions(team)+"/"+old+"/withdraw",Map.of("expectedVersion",4,"reason","补充测试目标"),true,key()));
        data(c.send("PUT",matching(team),matchingBody(5,List.of("LEARNING"),List.of("ASYNC")),true,key()));long fresh=submitAt(c,team,6).get("id").asLong();assertEquals("AWARD",snapshot(c,team,old).get("matching").get("goals").get(0).asText());assertEquals("LEARNING",snapshot(c,team,fresh).get("matching").get("goals").get(0).asText());
    }
    @Test void approvedTagsRequireExplicitRevisionAndPrivateChangesNeverRewriteApprovedSnapshot()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()));long id=submitAt(c,team,3).get("id").asLong();var reviewer=account("MODERATOR");var approved=approve(reviewer,id);long version=approved.get("teamVersion").asLong();
        assertEquals(409,c.send("PUT",matching(team),matchingBody(version,List.of("LEARNING"),List.of()),true,key()).statusCode());
        data(c.send("POST",recruitment(team)+"/revise",Map.of("expectedVersion",version),true,key()));data(c.send("PUT",matching(team),matchingBody(version+1,List.of("LEARNING"),List.of()),true,key()));
        assertEquals("AWARD",snapshot(c,team,id).get("matching").get("goals").get(0).asText());var publicView=data(new Client().send("GET","/teams/"+team,null,false,null));assertFalse(publicView.has("matching"));assertEquals("LEARNING",tags(c,team).get("goals").get(0).asText());
    }
    @Test void auditFailureRollsBackTagsVersionAndReceiptThenSameKeyRetries()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()));db.update("INSERT INTO team_draft_events(team_id,version,actor_id) VALUES(?,4,?)",team,c.user);String k=key();int notes=db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope);
        var body=matchingBody(3,List.of("LEARNING"),List.of());assertEquals(500,c.send("PUT",matching(team),body,true,k).statusCode());assertEquals("AWARD",tags(c,team).get("goals").get(0).asText());assertEquals(3,data(c.send("GET",matching(team),null,false,null)).get("teamVersion").asLong());assertEquals(notes,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_MATCHING_DRAFT_SAVE' AND idempotency_key=?",Integer.class,c.user,k));
        db.update("DELETE FROM team_draft_events WHERE team_id=? AND version=4",team);data(c.send("PUT",matching(team),body,true,k));assertEquals("LEARNING",tags(c,team).get("goals").get(0).asText());
    }
    @Test void submissionNotificationFailureRollsBackCopiedTagsAndAllowsSameKeyRetry()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()));NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("controlled submit failure after copying tags")).doCallRealMethod().when(target).publishTeamSubmission(eq(c.user),eq(scope),eq(revision),eq(team),anyLong(),eq("PENDING"));String k=key();var body=Map.of("expectedVersion",3,"eligibilityAcknowledged",true);
        assertEquals(500,c.send("POST",submissions(team),body,true,k).statusCode());assertEquals(0,count("team_submission_matching_tags",team));assertEquals(0,count("team_recruitment_submissions",team));assertEquals(3,data(c.send("GET",matching(team),null,false,null)).get("teamVersion").asLong());
        long id=data(c.send("POST",submissions(team),body,true,k)).get("id").asLong();assertEquals("AWARD",snapshot(c,team,id).get("matching").get("goals").get(0).asText());
    }
    @Test void archivedOrExpiredSourcesCannotAcceptNewTagWrites()throws Exception {
        var c=account();long team=prepared(c);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);assertEquals(404,c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()).statusCode());
        db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(1801));assertEquals(409,c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()).statusCode());assertEquals(0,count("team_matching_draft_tags",team));
    }
    @Test void dissolvedTeamAndExhaustedVersionCannotAcceptNewWrites()throws Exception {
        var c=account();long team=prepared(c);data(c.send("POST","/me/teams/"+team+"/dissolve",Map.of("expectedVersion",2,"reason","测试结束"),true,key()));assertEquals(409,c.send("PUT",matching(team),matchingBody(3,List.of(),List.of()),true,key()).statusCode());
        var other=account();long second=prepared(other);db.update("UPDATE teams SET version=? WHERE id=?",Long.MAX_VALUE,second);assertEquals(409,other.send("PUT",matching(second),matchingBody(Long.MAX_VALUE,List.of(),List.of()),true,key()).statusCode());
    }
    @Test void mysqlEnforcesVocabularyUniquenessAndSubmissionTeamContext()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()));long id=submitAt(c,team,3).get("id").asLong();var other=account();long second=prepared(other);
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_matching_draft_tags VALUES(?,'GOAL','FAKE')",team));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_matching_draft_tags VALUES(?,'GOAL','AWARD')",team));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_matching_draft_tags VALUES(-1,'GOAL','AWARD')"));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_submission_matching_tags VALUES(?,?,'GOAL','AWARD')",id,second));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_submission_matching_tags VALUES(?,?,'GOAL','AWARD')",id,team));
    }
    @Test void snapshotWithoutTagsNeverBorrowsLaterDraftSelections()throws Exception {
        var c=account();long team=prepared(c);long id=submitAt(c,team,2).get("id").asLong();data(c.send("POST",submissions(team)+"/"+id+"/withdraw",Map.of("expectedVersion",3,"reason","添加结构化目标"),true,key()));data(c.send("PUT",matching(team),matchingBody(4,List.of("AWARD"),List.of()),true,key()));assertEquals(0,snapshot(c,team,id).get("matching").get("goals").size());
    }
    @Test void simultaneousSaveAndSubmitNeverProduceMixedTagSnapshot()throws Exception {
        var c=account();long team=prepared(c);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var edit=pool.submit(()->{start.await();return c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key());});var submit=pool.submit(()->{start.await();return c.send("POST",submissions(team),Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key());});start.countDown();var a=edit.get(20,TimeUnit.SECONDS);var b=submit.get(20,TimeUnit.SECONDS);var codes=new ArrayList<>(List.of(a.statusCode(),b.statusCode()));Collections.sort(codes);assertEquals(List.of(200,409),codes);
            if(b.statusCode()==200)assertEquals(0,snapshot(c,team,data(b).get("id").asLong()).get("matching").get("goals").size());else assertEquals("AWARD",snapshot(c,team,submitAt(c,team,3).get("id").asLong()).get("matching").get("goals").get(0).asText());
        }finally{pool.shutdownNow();}
    }
    @Test void captainChangeRevokesOldOwnerAccessAndDoesNotPublishTags()throws Exception {
        var c=account();long team=prepared(c);data(c.send("PUT",matching(team),matchingBody(2,List.of("AWARD"),List.of()),true,key()));var successor=account();member(successor,team);db.update("UPDATE teams SET captain_id=? WHERE id=?",successor.user,team);
        assertEquals(404,c.send("GET",matching(team),null,false,null).statusCode());assertEquals(404,c.send("PUT",matching(team),matchingBody(3,List.of(),List.of()),true,key()).statusCode());assertEquals("AWARD",tags(successor,team).get("goals").get(0).asText());
    }
    @Test void responsesArePrivateAndGenericPublicRoutesCannotReadDraftTags()throws Exception {
        var c=account();long team=prepared(c);var response=c.send("GET",matching(team),null,false,null);assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertEquals(404,c.send("GET","/teams/"+team+"/matching-draft",null,false,null).statusCode());assertEquals(0,count("team_matching_draft_tags",team));
    }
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
        var c=new Client();c.token();String email="matching-tags-"+key()+"@example.invalid";
        c.user=Long.parseLong(data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化匹配条件测试","ageBand","ADULT"),true,null)).get("id").asText());users.add(c.user);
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
