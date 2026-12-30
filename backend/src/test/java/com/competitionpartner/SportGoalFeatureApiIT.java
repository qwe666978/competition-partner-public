package com.competitionpartner;

import java.net.*;
import java.math.BigDecimal;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.domain.PreparedMatch;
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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.matching-consent.reads-per-minute=1000","app.matching-consent.writes-per-minute=1000","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.personal-sport.reads-per-minute=1000","app.personal-sport.writes-per-minute=1000","app.matching-preview.reads-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class SportGoalFeatureApiIT {
    @Autowired com.competitionpartner.modules.matching.service.MatchingPreparationService preparation;
    @MockitoSpyBean com.competitionpartner.modules.matching.mapper.SportGoalFeatureMapper goalFacts;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.MatchingProfileMapper broadProfile;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportGoalMatchingService goals;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportTimeMatchingService timeChecks;
    static final String CONSENT="/me/sport-matching-consent",GOAL_CONSENT="/me/matching-consent";
    record Scenario(Client captain,Client viewer,long team,long submission,long sport) {}
    Scenario scenario(List<String> expectedGoals)throws Exception{
        var captain=account();long team=prepared(captain),sport=sport();
        data(captain.send("PUT",path(team),sportBody(2,sport),true,key()));
        data(captain.send("PUT",matching(team),matchingBody(3,expectedGoals,List.of()),true,key()));
        long sub=submitAt(captain,team,4).get("id").asLong();approve(account("MODERATOR"),sub);
        return new Scenario(captain,account(),team,sub,sport);
    }
    void projectReady(Scenario s)throws Exception{
        data(s.viewer.send("PUT","/me/sport-preference",Map.of("expectedVersion",0,"mode","SELECTED","sportIds",List.of(Long.toString(s.sport))),true,null));
        data(s.viewer.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null));
    }
    void personalGoals(Client c,List<String> selected)throws Exception{
        long version=data(c.send("GET","/me/matching-profile",null,false,null)).get("version").asLong();
        data(c.send("PUT","/me/matching-profile",Map.of("expectedVersion",version,"timeZone","Etc/UTC","cooperationMode","ONLINE","goals",selected,"cooperationPreferences",List.of(),"skills",List.of(),"availability",List.of()),true,null));
    }
    void goalGrant(Client c,boolean use,boolean display)throws Exception{
        long version=data(c.send("GET",GOAL_CONSENT,null,false,null)).get("version").asLong();
        data(c.send("PUT",GOAL_CONSENT,Map.of("expectedVersion",version,"useFields",use?List.of("GOALS"):List.of(),"displayFields",display?List.of("GOALS"):List.of()),true,null));
    }
    void ready(Scenario s,List<String> selected)throws Exception{projectReady(s);personalGoals(s.viewer,selected);goalGrant(s.viewer,true,false);}
    PreparedMatch preparedMatch(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow();}
    BigDecimal value(Scenario s){return preparedMatch(s).result().parts().stream().filter(p->p.feature()==Feature.GOAL).findFirst().orElseThrow().value();}
    JsonNode preview(Scenario s)throws Exception{return data(s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=5",null,false,null));}

    @Test void actualJaccardUsesUnionAndKeepsSevenFieldPrivateProjection()throws Exception{
        var s=scenario(List.of("LEARNING","AWARD"));ready(s,List.of("LEARNING","PORTFOLIO"));
        var prepared=preparedMatch(s);var r=prepared.result();assertEquals(0,new BigDecimal("0.3333333333333333333333333333333333").compareTo(value(s)));
        assertEquals(0,new BigDecimal("0.10").compareTo(r.coverage()));assertNull(r.rawScore());assertNull(r.displayScore());assertTrue(r.supportingReasons().isEmpty());assertTrue(prepared.displayable().isEmpty());
        var p=preview(s);assertEquals(7,p.size());assertEquals("NEEDS_CONFIRMATION",p.get("status").asText());
        for(String forbidden:List.of("LEARNING","AWARD","PORTFOLIO","goals","coverage","parts","score","0.333333"))assertFalse(p.toString().contains(forbidden),forbidden);
    }
    @Test void knownDisjointIsZeroAndIdenticalIsOneWithoutAFloor()throws Exception{
        var s=scenario(List.of("LEARNING"));ready(s,List.of("AWARD"));var r=preparedMatch(s).result();assertEquals(0,value(s).signum());
        assertEquals(0,new BigDecimal("0.10").compareTo(r.coverage()));assertFalse(r.missing().contains(Feature.GOAL));
        personalGoals(s.viewer,List.of("LEARNING"));assertEquals(0,BigDecimal.ONE.compareTo(value(s)));
    }
    @Test void defaultOffDoesNotReadSavedPersonalGoalsOrWholeProfile()throws Exception{
        var s=scenario(List.of("LEARNING"));projectReady(s);personalGoals(s.viewer,List.of("LEARNING"));clearInvocations(goalFacts,broadProfile);
        assertNull(value(s));verify(goalFacts,never()).personal(anyLong());verifyNoInteractions(broadProfile);
    }
    @Test void emptyTeamOrPersonalGoalListIsMissingNotZeroOrPerfect()throws Exception{
        var emptyTeam=scenario(List.of());ready(emptyTeam,List.of("LEARNING"));clearInvocations(goalFacts);assertNull(value(emptyTeam));verify(goalFacts,never()).permitted(anyLong());verify(goalFacts,never()).personal(anyLong());
        var emptyPersonal=scenario(List.of("LEARNING"));ready(emptyPersonal,List.of());assertNull(value(emptyPersonal));
    }
    @Test void projectGrantAndGoalGrantCannotReplaceEachOther()throws Exception{
        var s=scenario(List.of("LEARNING"));personalGoals(s.viewer,List.of("LEARNING"));goalGrant(s.viewer,true,false);clearInvocations(goalFacts);
        assertNull(value(s));verifyNoInteractions(goalFacts);
        projectReady(s);goalGrant(s.viewer,false,false);clearInvocations(goalFacts);assertNull(value(s));verify(goalFacts,never()).personal(anyLong());
    }
    @Test void revokeStopsNextReadAndKeepsPrivateGoalsAndSportsIntentGrant()throws Exception{
        var s=scenario(List.of("LEARNING"));ready(s,List.of("LEARNING"));assertNotNull(value(s));goalGrant(s.viewer,false,false);clearInvocations(goalFacts);
        assertNull(value(s));verify(goalFacts,never()).personal(anyLong());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_preference_tags WHERE user_id=? AND kind='GOAL'",Integer.class,s.viewer.user));
        assertTrue(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void frozenTeamGoalsDoNotFollowPrivateDraftOrReadCaptainAndOtherKinds()throws Exception{
        var s=scenario(List.of("LEARNING"));ready(s,List.of("LEARNING"));personalGoals(s.captain,List.of("AWARD"));
        db.update("DELETE FROM team_matching_draft_tags WHERE team_id=?",s.team);db.update("INSERT INTO team_matching_draft_tags VALUES(?,'GOAL','AWARD')",s.team);clearInvocations(goalFacts,broadProfile);
        assertEquals(0,BigDecimal.ONE.compareTo(value(s)));verify(goalFacts).personal(s.viewer.user);verify(goalFacts,never()).personal(s.captain.user);verifyNoInteractions(broadProfile);
    }
    @Test void failedProjectNeverInvokesGoalFeatureOrReadsGoalFacts()throws Exception{
        var s=scenario(List.of("LEARNING"));ready(s,List.of("LEARNING"));data(s.viewer.send("PUT","/me/sport-preference",Map.of("expectedVersion",1,"mode","NONE","sportIds",List.of()),true,null));clearInvocations(goals,goalFacts);
        assertEquals("EXCLUDED",preview(s).get("status").asText());verifyNoInteractions(goals,goalFacts);
    }
    @Test void unavailableSourceAndWrongVersionCannotReadPrivateGoals()throws Exception{
        var s=scenario(List.of("LEARNING"));ready(s,List.of("LEARNING"));clearInvocations(goalFacts);
        assertEquals(404,s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=4",null,false,null).statusCode());
        db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);assertEquals(404,s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=5",null,false,null).statusCode());verifyNoInteractions(goalFacts);
    }
    @Test void displayGrantDoesNotCreateAnOutwardSummaryAndNonAdultsOrDisabledUsersCannotUse()throws Exception{
        var s=scenario(List.of("LEARNING"));ready(s,List.of("LEARNING"));goalGrant(s.viewer,true,true);assertTrue(preparedMatch(s).displayable().isEmpty());assertFalse(preview(s).toString().contains("LEARNING"));
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",s.viewer.user);assertFalse(goalFacts.permitted(s.viewer.user));clearInvocations(goalFacts);assertEquals(403,s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=5",null,false,null).statusCode());verifyNoInteractions(goalFacts);
        db.update("UPDATE users SET age_band='ADULT',status='DISABLED' WHERE id=?",s.viewer.user);assertFalse(goalFacts.permitted(s.viewer.user));
    }
    @Test void featureRequiresAnEstablishedTransaction()throws Exception{clearInvocations(goalFacts);assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->goals.feature(1,2,HardState.PASS));verifyNoInteractions(goalFacts);}
    @Test void realConcurrentRevocationAffectsNextRequestNotInFlightSnapshot()throws Exception{
        var s=scenario(List.of("LEARNING"));ready(s,List.of("LEARNING"));var reached=new CountDownLatch(1);var resume=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(call->{var result=call.callRealMethod();reached.countDown();assertTrue(resume.await(15,TimeUnit.SECONDS));return result;}).when(timeChecks).check(eq(s.viewer.user),eq(s.submission),anyLong(),any(),any(),any(),any());
        try{var first=pool.submit(()->value(s));assertTrue(reached.await(15,TimeUnit.SECONDS));goalGrant(s.viewer,false,false);resume.countDown();assertEquals(0,BigDecimal.ONE.compareTo(first.get(20,TimeUnit.SECONDS)));doCallRealMethod().when(timeChecks).check(anyLong(),anyLong(),anyLong(),any(),any(),any(),any());clearInvocations(goalFacts);assertNull(value(s));verify(goalFacts,never()).personal(anyLong());}
        finally{resume.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    final List<Long> sportIds=new ArrayList<>();
    String path(long team){return "/me/teams/"+team+"/sport-draft";}
    long sport(){long id=insert("INSERT INTO matching_sports(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成球类',TRUE,1,?,?)","T_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));sportIds.add(id);return id;}
    Map<String,Object> sportBody(long version,Long id){var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",version);b.put("mode",id==null?"UNKNOWN":"SELECTED");b.put("sportId",id==null?null:id.toString());return b;}
    JsonNode draft(Client c,long team)throws Exception{return data(c.send("GET",path(team),null,false,null));}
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
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化团队赛事（非真实）','SPORTS','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,owner.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);
    }
    @AfterEach void cleanup(){
        for(long user:users){db.update("DELETE FROM user_preference_tags WHERE user_id=?",user);db.update("DELETE FROM user_matching_consent_events WHERE user_id=?",user);db.update("DELETE FROM user_matching_consents WHERE user_id=?",user);}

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
        for(long user:users){db.update("DELETE FROM user_sport_choices WHERE user_id=?",user);db.update("DELETE FROM user_sport_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_matching_consents WHERE user_id=?",user);}for(long sport:sportIds)db.update("DELETE FROM matching_sports WHERE id=?",sport);
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}


}
