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

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.domain.*;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.service.MatchingPreparationService;
import com.competitionpartner.modules.matching.mapper.MatchingPreparationMapper;
import com.competitionpartner.modules.user.mapper.MatchingProfileMapper;
import java.math.BigDecimal;
/** Synthetic SQL fixtures do not verify real competitions or human approval. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000","app.position-time-draft.reads-per-minute=1000"})
class MatchingLocationIT {
    @MockitoSpyBean com.competitionpartner.modules.matching.service.AuthorizedMatchingFeatures softReader;
    @Test void knownLocationFailureSkipsAllSoftProfileAssembly()throws Exception {
        var s=scenario();String a=city(),b=city();required(s,"SELECTED_CITIES",a);personal(s,"SELECTED_CITIES",true,false,b);
        var r=prepare(s);assertEquals(Group.EXCLUDED,r.result().group());
        verify(softReader,never()).read(anyLong(),anyLong(),anyLong(),anyList(),any(),any(),any(),any());
        assertNull(r.time());assertTrue(r.memberVersions().isEmpty());assertTrue(r.displayable().isEmpty());
        assertEquals(0,r.result().coverage().signum());assertNull(r.result().rawScore());
    }
    String city(){String n="合成地点-"+key();long id=insert("INSERT INTO matching_cities(region_name,city_name,enabled,version,created_at,updated_at) VALUES(?,'私有合成城市',TRUE,1,NOW(6),NOW(6))",n);cityIds.add(id);return Long.toString(id);}
    long position(Scenario s){return db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,s.team);}
    void required(Scenario s,String mode,String... ids){db.update("DELETE FROM team_submission_position_location_rules WHERE submission_id=?",s.submission);if(mode==null)return;db.update("INSERT INTO team_submission_position_location_rules VALUES(?,?,?)",s.submission,position(s),mode);int slot=0;for(String id:ids)db.update("INSERT INTO team_submission_position_location_cities VALUES(?,?,?,?, '冻结合成地区','冻结合成城市')",s.submission,position(s),id,++slot);}
    void personal(Scenario s,String mode,boolean use,boolean display,String... ids){db.update("INSERT INTO user_location_preferences VALUES(?,1,?,?,?,NOW(6)) ON DUPLICATE KEY UPDATE version=version+1,mode=VALUES(mode),use_for_matching=VALUES(use_for_matching),display_summary=VALUES(display_summary)",s.viewer.user,mode,use,display);db.update("DELETE FROM user_location_cities WHERE user_id=?",s.viewer.user);int slot=0;for(String id:ids)db.update("INSERT INTO user_location_cities VALUES(?,?,?)",s.viewer.user,id,++slot);}
    @Test void unknownAndAnyRoleDoNotReadPrivatePreferences()throws Exception{var s=scenario();personal(s,"ANY_CITY",true,true);clearInvocations(locationFacts);assertEquals(HardState.UNKNOWN,hard(prepare(s),"LOCATION"));required(s,"ANY_CITY");assertEquals(HardState.PASS,hard(prepare(s),"LOCATION"));verify(locationFacts,never()).permitted(anyLong());verify(locationFacts,never()).authorizedMode(anyLong());verify(locationFacts,never()).authorizedCities(anyLong());}
    @Test void missingOrRevokedGrantDoesNotReadPrivateModeOrCities()throws Exception{var s=scenario();String a=city();required(s,"SELECTED_CITIES",a);grant(s.viewer.user,true,true);assertEquals(HardState.UNKNOWN,hard(prepare(s),"LOCATION"));personal(s,"SELECTED_CITIES",false,false,a);clearInvocations(locationFacts);assertEquals(HardState.UNKNOWN,hard(prepare(s),"LOCATION"));verify(locationFacts,never()).authorizedMode(anyLong());verify(locationFacts,never()).authorizedCities(anyLong());}
    @Test void authorizedMatrixHasAnyIntersectionSemanticsAndNoScores()throws Exception{var s=scenario();String a=city(),b=city(),c=city();required(s,"SELECTED_CITIES",a,b);personal(s,"UNKNOWN",true,false);assertEquals(HardState.UNKNOWN,hard(prepare(s),"LOCATION"));personal(s,"ANY_CITY",true,false);assertEquals(HardState.PASS,hard(prepare(s),"LOCATION"));personal(s,"SELECTED_CITIES",true,false,b,c);assertEquals(HardState.PASS,hard(prepare(s),"LOCATION"));personal(s,"SELECTED_CITIES",true,false,c);var r=prepare(s);assertEquals(HardState.FAIL,hard(r,"LOCATION"));assertEquals(Group.EXCLUDED,r.result().group());assertNull(r.result().rawScore());assertNull(r.result().displayScore());assertTrue(r.displayable().isEmpty());assertNull(value(r,Feature.LOCATION));}
    @Test void disabledAnyReferencedCityIsUnknownEvenWhenOtherCityIntersects()throws Exception{var s=scenario();String a=city(),b=city();required(s,"SELECTED_CITIES",a,b);personal(s,"SELECTED_CITIES",true,false,a);db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",b);clearInvocations(locationFacts);assertEquals(HardState.UNKNOWN,hard(prepare(s),"LOCATION"));verify(locationFacts,never()).authorizedMode(anyLong());db.update("UPDATE matching_cities SET enabled=TRUE WHERE id=?",b);personal(s,"SELECTED_CITIES",true,false,a,b);db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",b);required(s,"SELECTED_CITIES",a);assertEquals(HardState.UNKNOWN,hard(prepare(s),"LOCATION"));}
    @Test void privateDraftAndOldTextNeverReplaceFrozenRequirement()throws Exception{var s=scenario();String a=city(),b=city();required(s,"SELECTED_CITIES",a);personal(s,"SELECTED_CITIES",true,false,b);db.update("INSERT INTO team_position_location_drafts VALUES(?,'ANY_CITY')",position(s));db.update("UPDATE team_recruitment_submissions SET city_text='旧文字',cooperation_mode='ONLINE' WHERE id=?",s.submission);assertEquals(HardState.FAIL,hard(prepare(s),"LOCATION"));}
    @Test void nextRequestSeesUseRevocationWithoutChangingOtherGrants()throws Exception{var s=scenario();String a=city();required(s,"SELECTED_CITIES",a);personal(s,"SELECTED_CITIES",true,false,a);assertEquals(HardState.PASS,hard(prepare(s),"LOCATION"));data(s.viewer.send("PUT","/me/location-preference",Map.of("expectedVersion",1,"mode","SELECTED_CITIES","cityIds",List.of(a),"useForMatching",false,"displaySummary",false),true,null));assertEquals(HardState.UNKNOWN,hard(prepare(s),"LOCATION"));}
    @Test void unsupportedDomainsAndBlockedContextsNeverReadPersonalCity()throws Exception{var s=scenario();String a=city();required(s,"SELECTED_CITIES",a);personal(s,"SELECTED_CITIES",true,true,a);for(String domain:List.of("SPORTS","ESPORTS","OTHER")){db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",domain,revision);clearInvocations(locationFacts);assertEquals(!domain.equals("OTHER")?Group.NEEDS_CONFIRMATION:Group.DOMAIN_UNSUPPORTED,prepare(s).result().group());verifyNoInteractions(locationFacts);}db.update("UPDATE competition_revisions SET category_code='TECHNOLOGY' WHERE id=?",revision);db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,NOW(6))",s.viewer.user,s.captain.user);clearInvocations(locationFacts);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());verifyNoInteractions(locationFacts);db.update("DELETE FROM user_blocks WHERE owner_user_id=? AND target_user_id=?",s.viewer.user,s.captain.user);}
    @Test void previewHasSevenFieldsAndGenericReasonOnly()throws Exception{var s=scenario();String a=city(),b=city();required(s,"SELECTED_CITIES",a);personal(s,"SELECTED_CITIES",true,false,b);var r=data(s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=3",null,false,null));assertEquals(7,r.size());assertEquals("EXCLUDED",r.get("status").asText());assertTrue(r.get("message").asText().contains("地点条件不满足"));assertFalse(r.toString().contains("合成城市"));assertFalse(r.toString().contains("cityIds"));assertFalse(r.has("score"));}
    @Test void rrRequestDoesNotMixNewRevocationIntoOldSnapshot()throws Exception{var s=scenario();String a=city();required(s,"SELECTED_CITIES",a);personal(s,"SELECTED_CITIES",true,false,a);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();var target=(com.competitionpartner.modules.matching.service.AuthorizedMatchingFeatures)AopTestUtils.getUltimateTargetObject(assembler);doAnswer(i->{entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("synthetic timeout");return i.callRealMethod();}).when(target).read(eq(s.viewer.user),eq(s.team),eq(s.submission),anyList(),any(),any(),any(),any());Future<PreparedMatch> pending=null;try{pending=pool.submit(()->prepare(s));assertTrue(entered.await(10,TimeUnit.SECONDS));db.update("UPDATE user_location_preferences SET use_for_matching=FALSE,display_summary=FALSE,version=2 WHERE user_id=?",s.viewer.user);}finally{release.countDown();try{if(pending!=null)assertEquals(HardState.PASS,hard(pending.get(20,TimeUnit.SECONDS),"LOCATION"));}finally{pool.shutdownNow();}}assertEquals(HardState.UNKNOWN,hard(prepare(s),"LOCATION"));}
    @Test void rrRequestDoesNotMixCityDisableButNextRequestSeesIt()throws Exception{var s=scenario();String a=city();required(s,"SELECTED_CITIES",a);personal(s,"ANY_CITY",true,false);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();var target=(com.competitionpartner.modules.matching.service.AuthorizedMatchingFeatures)AopTestUtils.getUltimateTargetObject(assembler);doAnswer(i->{entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("synthetic timeout");return i.callRealMethod();}).when(target).read(eq(s.viewer.user),eq(s.team),eq(s.submission),anyList(),any(),any(),any(),any());Future<PreparedMatch> pending=null;try{pending=pool.submit(()->prepare(s));assertTrue(entered.await(10,TimeUnit.SECONDS));db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",a);}finally{release.countDown();try{if(pending!=null)assertEquals(HardState.PASS,hard(pending.get(20,TimeUnit.SECONDS),"LOCATION"));}finally{pool.shutdownNow();}}assertEquals(HardState.UNKNOWN,hard(prepare(s),"LOCATION"));}
    @Autowired MatchingPreparationService matchingService;
    @MockitoSpyBean com.competitionpartner.modules.matching.mapper.MatchingLocationMapper locationFacts;
    @MockitoSpyBean MatchingPreparationMapper matchingFacts;
    @MockitoSpyBean MatchingProfileMapper matchingProfiles;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.AuthorizedMatchingFeatures assembler;
    record Scenario(Client captain,Client viewer,long team,long submission,long skill) {}
    Scenario scenario()throws Exception {
        var captain=account();long team=prepared(captain);
        long skill=db.queryForObject("SELECT id FROM skills WHERE enabled=TRUE AND domain='TECHNOLOGY' ORDER BY id LIMIT 1",Long.class);
        db.update("INSERT INTO team_position_skills(position_id,skill_id,required_level,importance,hard_required) SELECT id,?,5,2,FALSE FROM team_positions WHERE team_id=? AND code='DEV'",skill,team);
        long submission=submitAt(captain,team,2).get("id").asLong();approve(account("MODERATOR"),submission);
        return new Scenario(captain,account(),team,submission,skill);
    }
    PreparedMatch prepare(Scenario s){return matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow();}
    BigDecimal value(PreparedMatch result,Feature feature){return result.result().parts().stream().filter(p->p.feature()==feature).findFirst().orElseThrow().value();}
    HardState hard(PreparedMatch result,String code){return result.result().hardChecks().stream().filter(p->p.code().equals(code)).findFirst().orElseThrow().state();}
    void grant(long user,boolean use,boolean display) {
        db.update("INSERT INTO user_matching_consents(user_id,version,use_skills,use_common_time,use_goals,use_preferences,display_skills,display_common_time,display_goals,display_preferences,updated_at) VALUES(?,1,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE version=version+1,use_skills=VALUES(use_skills),use_common_time=VALUES(use_common_time),use_goals=VALUES(use_goals),use_preferences=VALUES(use_preferences),display_skills=VALUES(display_skills),display_common_time=VALUES(display_common_time),display_goals=VALUES(display_goals),display_preferences=VALUES(display_preferences)",user,use,use,use,use,display,display,display,display,Timestamp.from(NOW));
    }
    void level(long user,long skill,int level){db.update("INSERT INTO user_skills(user_id,skill_id,level) VALUES(?,?,?) ON DUPLICATE KEY UPDATE level=VALUES(level)",user,skill,level);}
    void knownSkills(Scenario s){grant(s.viewer.user,true,true);grant(s.captain.user,true,true);level(s.viewer.user,s.skill,4);level(s.captain.user,s.skill,2);}
    void tag(long user,String kind,String code){db.update("INSERT INTO user_preference_tags(user_id,kind,code) VALUES(?,?,?)",user,kind,code);}
    void frozenTag(Scenario s,String kind,String code){db.update("INSERT INTO team_submission_matching_tags(submission_id,team_id,kind,code) VALUES(?,?,?,?)",s.submission,s.team,kind,code);}
    void time(Scenario s,String mode,Double hours,boolean hard) {
        db.update("UPDATE competition_revisions SET registration_closes_at=? WHERE id=?",Timestamp.from(NOW.plus(Duration.ofDays(28))),revision);
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plus(Duration.ofDays(28))),s.submission);
        db.update("INSERT INTO team_submission_position_time_rules(submission_id,position_id,sync_mode,weekly_hours,hard_minimum) SELECT ?,id,?,?,? FROM team_positions WHERE team_id=? AND code='DEV'",s.submission,mode,hours,hard,s.team);
        db.update("UPDATE user_match_preferences SET time_zone='UTC' WHERE user_id=?",s.viewer.user);
        db.update("INSERT INTO user_availability(user_id,weekday,start_minute,end_minute) VALUES(?,3,600,720)",s.viewer.user);
        db.update("INSERT INTO team_submission_schedules(submission_id,team_id,time_zone) VALUES(?,?,'UTC')",s.submission,s.team);
        db.update("INSERT INTO team_submission_schedule_slots(submission_id,slot_number,weekday,start_minute,end_minute) VALUES(?,0,3,600,720)",s.submission);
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
        var c=new Client();c.token();String email="matching-location-"+key()+"@example.invalid";
        c.user=Long.parseLong(data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化匹配适配测试","ageBand","ADULT"),true,null)).get("id").asText());users.add(c.user);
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
    final List<Long> cityIds=new ArrayList<>();
    @AfterEach void cleanup(){
        for(long user:users)db.update("DELETE FROM user_blocks WHERE owner_user_id=? OR target_user_id=?",user,user);
        if(scope!=0){db.update("UPDATE teams SET approved_submission_id=NULL,recruitment_edit_base_id=NULL WHERE scope_id=?",scope);String teams="SELECT id FROM teams WHERE scope_id="+scope;
            db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions s ON s.id=e.submission_id WHERE s.scope_id=?",scope);
            db.update("DELETE FROM team_position_events WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM notifications WHERE scope_id=?",scope);db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);
            db.update("DELETE e FROM team_request_events e JOIN team_requests r ON r.id=e.request_id WHERE r.scope_id=?",scope);db.update("DELETE p FROM pending_team_requests p JOIN team_requests r ON r.id=p.request_id WHERE r.scope_id=?",scope);db.update("DELETE FROM team_requests WHERE scope_id=?",scope);
            db.update("DELETE FROM team_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);
            db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.team_id IN ("+teams+")");db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_recruitment_submissions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_draft_events WHERE team_id IN ("+teams+")");db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+teams+")");db.update("DELETE FROM team_positions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_revisions WHERE team_id IN ("+teams+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
            db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);db.update("DELETE FROM competition_scopes WHERE id=?",scope);db.update("DELETE FROM competition_events WHERE id=?",event);db.update("DELETE FROM competition_series WHERE id=?",series);
        }
        for(long user:users)db.update("DELETE FROM user_location_preferences WHERE user_id=?",user);for(long city:cityIds)db.update("DELETE FROM matching_cities WHERE id=?",city);
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}
}
