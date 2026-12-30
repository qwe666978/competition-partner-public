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

/** Synthetic SQL fixtures do not verify real competitions or human approval. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.personal-game.reads-per-minute=1000","app.personal-game.writes-per-minute=1000","app.game-platform-consent.reads-per-minute=1000","app.game-platform-consent.writes-per-minute=1000","app.personal-game-platforms.writes-per-minute=1000","app.personal-game-platforms.reads-per-minute=1000","app.team-game-platform.actions-per-minute=1000","app.game-consent.reads-per-minute=1000","app.game-consent.writes-per-minute=1000","app.matching-preview.reads-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class GamePlatformMatchingApiIT {
    @Autowired com.competitionpartner.modules.matching.service.MatchingPreparationService preparation;
    @Autowired com.competitionpartner.modules.user.service.GamePlatformConsentService consentService;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.PersonalGamePlatformMapper personal;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.GamePlatformConsentMapper consentMapper;
    static final String CONSENT="/me/game-platform-matching-consent";
    record Scenario(Client captain,Client viewer,long team,long submission,long game,long platform) {}
    long platform(long game){return insert("INSERT INTO matching_game_platforms(game_id,code,name,enabled,version,created_at,updated_at) VALUES(?,?,'合成平台，非真实资料',TRUE,1,?,?)",game,"P_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));}
    Scenario scenario()throws Exception{
        var captain=account();long team=prepared(captain),game=game(),platform=platform(game);
        data(captain.send("PUT",path(team),gameBody(2,game),true,key()));
        data(captain.send("PUT","/me/teams/"+team+"/game-platform-draft",Map.of("expectedVersion",3,"mode","SELECTED","platformId",Long.toString(platform)),true,key()));
        long submission=submitAt(captain,team,4).get("id").asLong();approve(account("MODERATOR"),submission);
        var viewer=account();data(viewer.send("PUT","/me/game-preference",Map.of("expectedVersion",0,"mode","SELECTED","gameIds",List.of(Long.toString(game))),true,null));
        data(viewer.send("PUT","/me/game-matching-consent",Map.of("expectedVersion",0,"useForMatching",true),true,null));
        return new Scenario(captain,viewer,team,submission,game,platform);
    }
    void grant(Client c,boolean use)throws Exception{long v=data(c.send("GET",CONSENT,null,false,null)).get("version").asLong();data(c.send("PUT",CONSENT,Map.of("expectedVersion",v,"useForMatching",use),true,null));}
    void profile(Scenario s,String mode,Long... choices)throws Exception{
        String path="/me/game-platform-preferences/"+s.game;
        long version=data(s.viewer.send("GET",path,null,false,null)).get("version").asLong();
        data(s.viewer.send("PUT",path,Map.of("expectedVersion",version,"mode",mode,"platformIds",Arrays.stream(choices).map(Object::toString).toList()),true,null));
    }
    String check(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow().result().hardChecks().stream().filter(h->h.code().equals("ESPORT_PLATFORM")).findFirst().orElseThrow().state().name();}
    HttpResponse<String> response(Scenario s)throws Exception{return s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=5",null,false,null);}
    @Test void defaultIsReadOnlyAndUnauthorizedPrivateIntentIsNeverRead()throws Exception{
        var s=scenario();profile(s,"SELECTED",s.platform);clearInvocations(personal);
        var consent=data(s.viewer.send("GET",CONSENT,null,false,null));assertEquals(0,consent.get("version").asLong());assertFalse(consent.get("useForMatching").asBoolean());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_platform_matching_consents WHERE user_id=?",Integer.class,s.viewer.user));
        assertEquals("UNKNOWN",check(s));verifyNoInteractions(personal);
        var r=data(response(s));assertEquals(7,r.size());assertEquals("NEEDS_CONFIRMATION",r.get("status").asText());assertFalse(r.has("score"));assertFalse(r.toString().contains("合成平台"));
    }
    @Test void noneMismatchIntersectionAndUnknownFollowMatrix()throws Exception{
        var s=scenario();grant(s.viewer,true);assertEquals("UNKNOWN",check(s));
        profile(s,"NONE");assertEquals("FAIL",check(s));assertEquals("EXCLUDED",data(response(s)).get("status").asText());
        profile(s,"SELECTED",platform(s.game));assertEquals("FAIL",check(s));
        profile(s,"SELECTED",s.platform);assertEquals("PASS",check(s));var r=data(response(s));assertEquals("NEEDS_CONFIRMATION",r.get("status").asText());assertEquals(7,r.size());assertFalse(r.has("coverage"));
        profile(s,"UNKNOWN");assertEquals("UNKNOWN",check(s));
    }
    @Test void gameFailureOrRevokedGameConsentStopsPlatformReads()throws Exception{
        var s=scenario();grant(s.viewer,true);profile(s,"SELECTED",s.platform);
        data(s.viewer.send("PUT","/me/game-matching-consent",Map.of("expectedVersion",1,"useForMatching",false),true,null));clearInvocations(personal);
        assertEquals("UNKNOWN",check(s));verifyNoInteractions(personal);
        db.update("UPDATE user_game_matching_consents SET use_for_matching=TRUE WHERE user_id=?",s.viewer.user);db.update("UPDATE user_game_preferences SET mode='NONE' WHERE user_id=?",s.viewer.user);clearInvocations(personal);
        assertEquals("UNKNOWN",check(s));assertEquals("EXCLUDED",data(response(s)).get("status").asText());verifyNoInteractions(personal);
    }
    @Test void revocationPreservesPrivateChoicesAndOtherGrants()throws Exception{
        var s=scenario();profile(s,"NONE");grant(s.viewer,true);assertEquals("FAIL",check(s));grant(s.viewer,false);clearInvocations(personal);assertEquals("UNKNOWN",check(s));verifyNoInteractions(personal);
        assertEquals("NONE",db.queryForObject("SELECT mode FROM user_game_platform_preferences WHERE user_id=? AND game_id=?",String.class,s.viewer.user,s.game));
        assertTrue(data(s.viewer.send("GET","/me/game-matching-consent",null,false,null)).get("useForMatching").asBoolean());
        assertFalse(data(s.captain.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void disabledRequirementsAndSelectedReferencesAreUnknown()throws Exception{
        var s=scenario();long other=platform(s.game);profile(s,"SELECTED",s.platform,other);grant(s.viewer,true);
        db.update("UPDATE matching_game_platforms SET enabled=FALSE WHERE id=?",other);assertEquals("UNKNOWN",check(s));
        db.update("UPDATE matching_game_platforms SET enabled=TRUE WHERE id=?",other);db.update("UPDATE matching_game_platforms SET enabled=FALSE WHERE id=?",s.platform);clearInvocations(personal);assertEquals("UNKNOWN",check(s));verifyNoInteractions(personal);
        db.update("UPDATE matching_game_platforms SET enabled=TRUE WHERE id=?",s.platform);db.update("UPDATE matching_games SET enabled=FALSE WHERE id=?",s.game);clearInvocations(personal);assertEquals("UNKNOWN",check(s));verifyNoInteractions(personal);
    }
    @Test void onlyFrozenPlatformIsUsedAndMissingRequirementReadsNoPrivateData()throws Exception{
        var s=scenario();profile(s,"SELECTED",s.platform);grant(s.viewer,true);
        db.update("UPDATE team_game_platform_drafts SET platform_id=? WHERE team_id=?",platform(s.game),s.team);assertEquals("PASS",check(s));
        db.update("DELETE FROM team_submission_game_platforms WHERE submission_id=?",s.submission);clearInvocations(personal);assertEquals("UNKNOWN",check(s));verifyNoInteractions(personal);
    }
    @Test void strictSessionCsrfIdentityAndTypesProtectConsent()throws Exception{
        var c=account();assertEquals(401,new Client().send("GET",CONSENT,null,false,null).statusCode());assertEquals(403,c.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",true),false,null).statusCode());
        assertEquals(400,c.send("GET",CONSENT+"?userId="+c.user,null,false,null).statusCode());
        for(Object use:List.of("true",1))assertEquals(400,c.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",use),true,null).statusCode());
        for(Object version:List.of("0",0.5,-1))assertEquals(400,c.send("PUT",CONSENT,Map.of("expectedVersion",version,"useForMatching",true),true,null).statusCode());
        assertEquals(400,c.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",true,"actorId",c.user),true,null).statusCode());
        assertEquals(400,c.send("PUT",CONSENT,Map.of("expectedVersion",0),true,null).statusCode());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_platform_matching_consents WHERE user_id=?",Integer.class,c.user));
    }
    @Test void concurrentFirstSavesHaveOneWinnerAndStaleVersionCannotReplay()throws Exception{
        var c=account();var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try{var jobs=new ArrayList<Future<Integer>>();for(int i=0;i<2;i++)jobs.add(pool.submit(()->{ready.countDown();go.await();return c.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null).statusCode();}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var codes=new ArrayList<Integer>();for(var job:jobs)codes.add(job.get(30,TimeUnit.SECONDS));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
        assertEquals(409,c.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",false),true,null).statusCode());assertEquals(1,data(c.send("GET",CONSENT,null,false,null)).get("version").asLong());
    }
    @Test void accountAgeAndStatusAreRecheckedAndTeensCanRevoke()throws Exception{
        var s=scenario();grant(s.viewer,true);db.update("UPDATE users SET age_band='TEEN' WHERE id=?",s.viewer.user);
        assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(s.viewer.user,new com.competitionpartner.modules.user.dto.GamePlatformConsentDtos.Update(1L,true)));
        assertEquals(0,consentMapper.permitted(s.viewer.user));consentService.save(s.viewer.user,new com.competitionpartner.modules.user.dto.GamePlatformConsentDtos.Update(1L,false));
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",s.viewer.user);assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(s.viewer.user,new com.competitionpartner.modules.user.dto.GamePlatformConsentDtos.Update(2L,true)));
    }
    @Test void databaseChangeRollsBackWhenSaveFailsAfterUpdate()throws Exception{
        var c=account();grant(c,true);
        // The MyBatis mapper is an interface proxy, so callRealMethod is unavailable.
        // Execute real SQL in the service's transaction, then inject a failure after the write.
        doAnswer(call->{db.update("UPDATE user_game_platform_matching_consents SET version=version+1,use_for_matching=FALSE WHERE user_id=? AND version=1",c.user);throw new IllegalStateException("synthetic failure after SQL");}).when(consentMapper).update(eq(c.user),eq(1L),eq(false),any());
        assertThrows(IllegalStateException.class,()->consentService.save(c.user,new com.competitionpartner.modules.user.dto.GamePlatformConsentDtos.Update(1L,false)));
        assertEquals(1,consentMapper.find(c.user).version());assertTrue(consentMapper.find(c.user).useForMatching());
    }
    @Test void blockedOrStalePreviewNeverLoadsPlatformIntent()throws Exception{
        var s=scenario();grant(s.viewer,true);clearInvocations(personal);
        assertEquals(404,s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=4",null,false,null).statusCode());
        db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,?)",s.captain.user,s.viewer.user,Timestamp.from(NOW));assertEquals(404,response(s).statusCode());verifyNoInteractions(personal);
    }
    final List<Long> gameIds=new ArrayList<>();
    String path(long team){return "/me/teams/"+team+"/game-draft";}
    long game(){long id=insert("INSERT INTO matching_games(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成电竞游戏',TRUE,1,?,?)","T_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));gameIds.add(id);return id;}
    Map<String,Object> gameBody(long version,Long id){var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",version);b.put("mode",id==null?"UNKNOWN":"SELECTED");b.put("gameId",id==null?null:id.toString());return b;}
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
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化团队赛事（非真实）','ESPORTS','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,owner.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);
    }
    @AfterEach void cleanup(){
        if(scope!=0){db.update("UPDATE teams SET approved_submission_id=NULL,recruitment_edit_base_id=NULL WHERE scope_id=?",scope);String teams="SELECT id FROM teams WHERE scope_id="+scope;
            db.update("DELETE FROM team_game_platform_drafts WHERE team_id IN ("+teams+")");
            db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions s ON s.id=e.submission_id WHERE s.scope_id=?",scope);
            db.update("DELETE FROM team_position_events WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM notifications WHERE scope_id=?",scope);db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);
            db.update("DELETE FROM team_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);
            db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.team_id IN ("+teams+")");db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_recruitment_submissions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_draft_events WHERE team_id IN ("+teams+")");db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+teams+")");db.update("DELETE FROM team_positions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_revisions WHERE team_id IN ("+teams+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
            db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);db.update("DELETE FROM competition_scopes WHERE id=?",scope);db.update("DELETE FROM competition_events WHERE id=?",event);db.update("DELETE FROM competition_series WHERE id=?",series);
        }
        for(long user:users){db.update("DELETE FROM user_game_platform_matching_consents WHERE user_id=?",user);db.update("DELETE FROM user_game_platform_choices WHERE user_id=?",user);db.update("DELETE FROM user_game_platform_preferences WHERE user_id=?",user);db.update("DELETE FROM user_game_choices WHERE user_id=?",user);db.update("DELETE FROM user_game_preferences WHERE user_id=?",user);db.update("DELETE FROM user_game_matching_consents WHERE user_id=?",user);}for(long game:gameIds){db.update("DELETE FROM matching_game_platforms WHERE game_id=?",game);db.update("DELETE FROM matching_games WHERE id=?",game);}
        for(long user:users){db.update("DELETE FROM user_blocks WHERE owner_user_id=? OR target_user_id=?",user,user);db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}


}
