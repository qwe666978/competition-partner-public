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
class SportPreviewReadApiIT {
    @Autowired com.competitionpartner.modules.matching.service.MatchingPreparationService preparation;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportHardFilter hardFilter;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportTimeMatchingService times;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportPositionMatchingService positions;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportLevelMatchingService levels;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportVenueMatchingService venues;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportGoalMatchingService goals;
    @MockitoSpyBean com.competitionpartner.modules.matching.mapper.SportAsyncPreferenceMapper async;
    @MockitoSpyBean com.competitionpartner.modules.matching.mapper.SportGoalFeatureMapper goalFacts;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.SportTimeProfileMapper timeProfiles;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.MatchingProfileMapper broadProfile;
    @MockitoSpyBean com.competitionpartner.modules.team.mapper.TeamScheduleMapper schedules;
    static final String PROJECT="/me/sport-matching-consent",TIME="/me/sport-time-matching-consent",PREF="/me/matching-consent";
    record Scenario(Client captain,Client viewer,long team,long submission,long sport) {}
    Scenario scenario(List<String> expectedPrefs)throws Exception{return scenario(expectedPrefs,false,false);}
    Scenario scenario(List<String> expectedPrefs,boolean sync,boolean hard)throws Exception{
        var c=account();long team=prepared(c),sport=sport();data(c.send("PUT",path(team),sportBody(2,sport),true,key()));
        data(c.send("PUT",matching(team),matchingBody(3,List.of(),expectedPrefs),true,key()));
        long v=4;if(sync){data(c.send("PUT","/me/teams/"+team+"/schedule-draft",Map.of("expectedVersion",v,"timeZone","Etc/UTC","availability",List.of(Map.of("weekday",3,"startMinute",600,"endMinute",720))),true,key()));v++;}
        var rule=new LinkedHashMap<String,Object>();rule.put("syncMode",sync?"REQUIRED":"NOT_REQUIRED");rule.put("weeklyHours",sync?2:null);rule.put("hardMinimum",hard);
        data(c.send("PUT","/me/teams/"+team+"/position-time-draft",Map.of("expectedVersion",v,"positions",List.of(Map.of("positionCode","DEV","timeRequirement",rule))),true,key()));
        long sub=submitAt(c,team,v+1).get("id").asLong();approve(account("MODERATOR"),sub);return new Scenario(c,account(),team,sub,sport);
    }
    void projectReady(Scenario s)throws Exception{
        data(s.viewer.send("PUT","/me/sport-preference",Map.of("expectedVersion",0,"mode","SELECTED","sportIds",List.of(Long.toString(s.sport))),true,null));
        data(s.viewer.send("PUT",PROJECT,Map.of("expectedVersion",0,"useForMatching",true),true,null));
    }
    void personal(Client c,List<String> codes)throws Exception{
        long v=data(c.send("GET","/me/matching-profile",null,false,null)).get("version").asLong();
        data(c.send("PUT","/me/matching-profile",Map.of("expectedVersion",v,"timeZone","Etc/UTC","cooperationMode","ONLINE","goals",List.of(),"cooperationPreferences",codes,"skills",List.of(),"availability",List.of()),true,null));
    }
    void timeGrant(Client c,boolean use)throws Exception{long v=data(c.send("GET",TIME,null,false,null)).get("version").asLong();data(c.send("PUT",TIME,Map.of("expectedVersion",v,"useForMatching",use),true,null));}
    void prefGrant(Client c,boolean use,boolean display)throws Exception{long v=data(c.send("GET",PREF,null,false,null)).get("version").asLong();data(c.send("PUT",PREF,Map.of("expectedVersion",v,"useFields",use?List.of("PREFERENCES"):List.of(),"displayFields",display?List.of("PREFERENCES"):List.of()),true,null));}
    void ready(Scenario s)throws Exception{projectReady(s);personal(s.viewer,List.of("ASYNC"));timeGrant(s.viewer,true);prefGrant(s.viewer,true,false);}
    PreparedMatch preparedMatch(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow();}
    BigDecimal value(Scenario s){return preparedMatch(s).result().parts().stream().filter(p->p.feature()==Feature.TIME).findFirst().orElseThrow().value();}
    void clearReads(){clearInvocations(times,positions,levels,venues,goals,async,goalFacts,timeProfiles,broadProfile,schedules,hardFilter);}
    void noSoftReads(){
        verify(times,never()).feature(anyLong(),anyLong(),anyLong(),any(),any(),any(),any());
        verify(positions,never()).compatibility(anyLong(),anyLong(),anyLong(),any());
        verify(levels,never()).feature(anyLong(),anyLong(),anyLong(),any());
        verify(venues,never()).coverage(anyLong(),anyLong(),any());verify(goals,never()).feature(anyLong(),anyLong(),any());
        verifyNoInteractions(async,goalFacts,broadProfile);
    }
    JsonNode preview(Scenario s)throws Exception{
        long version=db.queryForObject("SELECT submitted_version FROM team_recruitment_submissions WHERE id=?",Long.class,s.submission);
        return data(s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion="+version,null,false,null));
    }
    JsonNode page(Scenario s)throws Exception{return data(s.viewer.send("GET","/me/matches/positions?categoryCode=SPORTS",null,false,null));}
    void minimal(JsonNode p){assertEquals(7,p.size());for(var forbidden:List.of("score","coverage","parts","ASYNC","timeZone","weeklyOverlapHours","cooperationPreferences"))assertFalse(p.toString().contains(forbidden),forbidden);}
    void timeProfile(Client c,int from,int to)throws Exception{
        long v=data(c.send("GET","/me/matching-profile",null,false,null)).get("version").asLong();
        data(c.send("PUT","/me/matching-profile",Map.of("expectedVersion",v,"timeZone","Etc/UTC","cooperationMode","ONLINE","goals",List.of(),"cooperationPreferences",List.of("ASYNC"),"skills",List.of(),"availability",List.of(Map.of("weekday",3,"startMinute",from,"endMinute",to))),true,null));
    }
    @Test void internalTimeStillCalculatesButHttpPreviewNeverReadsSoftFeatures()throws Exception{
        var s=scenario(List.of("ASYNC"));ready(s);assertEquals(BigDecimal.ONE,value(s));var full=preparedMatch(s);clearReads();
        var hard=preparation.prepareForPreview(s.viewer.user,s.team,s.submission,"DEV").orElseThrow();
        assertEquals(full.result().hardChecks(),hard.result().hardChecks());assertEquals(full.result().group(),hard.result().group());
        assertTrue(hard.result().parts().stream().allMatch(p->p.value()==null));assertEquals(0,hard.result().coverage().signum());
        var p=preview(s);minimal(p);assertEquals("NEEDS_CONFIRMATION",p.get("status").asText());noSoftReads();verifyNoInteractions(timeProfiles,schedules);
    }
    @Test void candidateListDoesNotCalculateAnySportSoftFeatureEvenWithValidGrants()throws Exception{
        var s=scenario(List.of("ASYNC"));ready(s);clearReads();var p=page(s);assertEquals(4,p.size());assertEquals(1,p.get("items").size());minimal(p.at("/items/0/preview"));
        noSoftReads();verifyNoInteractions(timeProfiles,schedules);verify(hardFilter).check(eq(s.viewer.user),eq(s.submission),anyLong(),eq(NOW),any(),any());
    }
    @Test void unavailableSoftCalculatorCannotBreakTheHardOnlyPublicViews()throws Exception{
        var s=scenario(List.of("ASYNC"));ready(s);clearReads();
        var target=(com.competitionpartner.modules.matching.service.SportTimeMatchingService)AopTestUtils.getUltimateTargetObject(times);
        doThrow(new IllegalStateException("synthetic soft calculation failure")).when(target).feature(anyLong(),anyLong(),anyLong(),any(),any(),any(),any());
        try{minimal(preview(s));assertEquals(1,page(s).get("items").size());noSoftReads();assertThrows(IllegalStateException.class,()->preparedMatch(s));}
        finally{doCallRealMethod().when(target).feature(anyLong(),anyLong(),anyLong(),any(),any(),any(),any());}
    }
    @Test void missingProjectAuthorizationRemainsUnknownWithoutSoftReads()throws Exception{
        var s=scenario(List.of("ASYNC"));personal(s.viewer,List.of("ASYNC"));timeGrant(s.viewer,true);prefGrant(s.viewer,true,false);clearReads();
        assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());assertEquals(1,page(s).get("items").size());noSoftReads();verifyNoInteractions(timeProfiles,schedules);
    }
    @Test void projectHardFailureStillExcludesBothPublicEntryPoints()throws Exception{
        var s=scenario(List.of("ASYNC"));ready(s);long v=data(s.viewer.send("GET","/me/sport-preference",null,false,null)).get("version").asLong();
        data(s.viewer.send("PUT","/me/sport-preference",Map.of("expectedVersion",v,"mode","NONE","sportIds",List.of()),true,null));clearReads();
        var p=preview(s);minimal(p);assertEquals("EXCLUDED",p.get("status").asText());assertTrue(page(s).get("items").isEmpty());noSoftReads();verifyNoInteractions(timeProfiles,schedules);
    }
    @Test void optionalSynchronousPreferenceDoesNotReadPersonalOrTeamSlots()throws Exception{
        var s=scenario(List.of("ASYNC"),true,false);ready(s);timeProfile(s.viewer,600,720);clearReads();
        assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());assertEquals(1,page(s).get("items").size());noSoftReads();verifyNoInteractions(timeProfiles,schedules);
    }
    @Test void requiredTimeStillReadsAuthorizedSlotsAndExcludesKnownFailure()throws Exception{
        var s=scenario(List.of("ASYNC"),true,true);ready(s);timeProfile(s.viewer,600,720);clearReads();
        assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());
        verify(timeProfiles).zone(s.viewer.user);verify(timeProfiles).slots(s.viewer.user);verify(schedules).submittedZone(s.submission);verify(schedules).submittedSlots(s.submission);noSoftReads();
        timeProfile(s.viewer,780,840);clearReads();var p=preview(s);minimal(p);assertEquals("EXCLUDED",p.get("status").asText());assertTrue(page(s).get("items").isEmpty());noSoftReads();
    }
    @Test void revokedTimeUsePreventsPrivateSlotReadWhileKeepingPendingView()throws Exception{
        var s=scenario(List.of("ASYNC"),true,true);ready(s);timeProfile(s.viewer,600,720);timeGrant(s.viewer,false);clearReads();
        assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());assertEquals(1,page(s).get("items").size());noSoftReads();verifyNoInteractions(timeProfiles);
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
        for(long user:users){db.update("DELETE FROM user_sport_time_matching_consents WHERE user_id=?",user);db.update("DELETE FROM user_preference_tags WHERE user_id=?",user);db.update("DELETE FROM user_matching_consent_events WHERE user_id=?",user);db.update("DELETE FROM user_matching_consents WHERE user_id=?",user);}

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
