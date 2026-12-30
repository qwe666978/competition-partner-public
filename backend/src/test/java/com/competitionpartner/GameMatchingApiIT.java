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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.personal-game.reads-per-minute=1000","app.personal-game.writes-per-minute=1000","app.game-consent.reads-per-minute=1000","app.game-consent.writes-per-minute=1000","app.matching-preview.reads-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class GameMatchingApiIT {
    @Autowired com.competitionpartner.modules.matching.service.MatchingPreparationService preparation;
    @Autowired com.competitionpartner.modules.user.service.GameConsentService consentService;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.PersonalGameMapper personal;
    static final String CONSENT="/me/game-matching-consent";
    record Scenario(Client captain,Client viewer,long team,long submission,long game) {}
    Scenario scenario()throws Exception{var c=account();long team=prepared(c),s=game();data(c.send("PUT",path(team),gameBody(2,s),true,key()));long id=submitAt(c,team,3).get("id").asLong();approve(account("MODERATOR"),id);return new Scenario(c,account(),team,id,s);}
    JsonNode preview(Scenario s)throws Exception{return data(s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=4",null,false,null));}
    String check(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow().result().hardChecks().stream().filter(h->h.code().equals("ESPORT_GAME")).findFirst().orElseThrow().state().name();}
    void grant(Client c,boolean use)throws Exception{long v=data(c.send("GET",CONSENT,null,false,null)).get("version").asLong();data(c.send("PUT",CONSENT,Map.of("expectedVersion",v,"useForMatching",use),true,null));}
    void profile(Client c,String mode,Long... ids)throws Exception{long v=data(c.send("GET","/me/game-preference",null,false,null)).get("version").asLong();data(c.send("PUT","/me/game-preference",Map.of("expectedVersion",v,"mode",mode,"gameIds",Arrays.stream(ids).map(Object::toString).toList()),true,null));}
    @Test void ungrantedIntentIsNeverReadAndResponseStaysMinimal()throws Exception{
      var s=scenario();profile(s.viewer,"SELECTED",s.game);clearInvocations(personal);var r=preview(s);
      assertEquals("NEEDS_CONFIRMATION",r.get("status").asText());assertEquals(7,r.size());verify(personal,never()).find(anyLong());verify(personal,never()).choices(anyLong());
      assertFalse(r.toString().contains("合成电竞游戏"));assertFalse(r.has("score"));assertTrue(r.get("message").asText().contains("赛季、段位资料或授权待确认"));
    }
    @Test void explicitNoneMismatchAndIntersectionFollowConfirmedMatrix()throws Exception{
      var s=scenario();grant(s.viewer,true);assertEquals("UNKNOWN",check(s));profile(s.viewer,"UNKNOWN");assertEquals("UNKNOWN",check(s));profile(s.viewer,"NONE");assertEquals("FAIL",check(s));assertEquals("EXCLUDED",preview(s).get("status").asText());
      profile(s.viewer,"SELECTED",game());assertEquals("FAIL",check(s));
      profile(s.viewer,"SELECTED",s.game);assertEquals("PASS",check(s));var r=preview(s);assertEquals("NEEDS_CONFIRMATION",r.get("status").asText());assertEquals(7,r.size());assertFalse(r.has("coverage"));assertFalse(r.has("score"));
    }
    @Test void disabledRelatedChoiceOrMissingTeamDeclarationIsUnknown()throws Exception{
      var s=scenario();long other=game();profile(s.viewer,"SELECTED",s.game,other);grant(s.viewer,true);db.update("UPDATE matching_games SET enabled=FALSE WHERE id=?",other);assertEquals("UNKNOWN",check(s));
      db.update("UPDATE matching_games SET enabled=TRUE WHERE id=?",other);db.update("UPDATE matching_games SET enabled=FALSE WHERE id=?",s.game);assertEquals("UNKNOWN",check(s));
      db.update("DELETE FROM team_submission_games WHERE submission_id=?",s.submission);clearInvocations(personal);assertEquals("UNKNOWN",check(s));verify(personal,never()).find(anyLong());
    }
    @Test void revocationTakesEffectWithoutRemovingPrivateIntentOrOtherGrants()throws Exception{
      var s=scenario();profile(s.viewer,"NONE");grant(s.viewer,true);assertEquals("FAIL",check(s));grant(s.viewer,false);clearInvocations(personal);assertEquals("UNKNOWN",check(s));verify(personal,never()).find(anyLong());
      assertEquals("NONE",data(s.viewer.send("GET","/me/game-preference",null,false,null)).get("mode").asText());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_matching_consents WHERE user_id=?",Integer.class,s.viewer.user));
      assertEquals(409,s.viewer.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null).statusCode());
      assertFalse(data(s.captain.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void consentIsPrivateStrictAndCsrfProtected()throws Exception{
      var c=account();assertFalse(data(c.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());assertEquals(401,new Client().send("GET",CONSENT,null,false,null).statusCode());
      assertEquals(403,c.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",true),false,null).statusCode());assertEquals(400,c.send("GET",CONSENT+"?userId="+c.user,null,false,null).statusCode());
      for(Object use:List.of("true",1)){assertEquals(400,c.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",use),true,null).statusCode());}
      assertEquals(400,c.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",true,"actorId",c.user),true,null).statusCode());
    }
    @Test void consentConcurrentSavesHaveOneWinnerAndTeensCannotEnable()throws Exception{
      var c=account();var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
      try{var jobs=new ArrayList<Future<Integer>>();for(int i=0;i<2;i++)jobs.add(pool.submit(()->{ready.countDown();go.await();return c.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null).statusCode();}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var codes=new ArrayList<Integer>();for(var j:jobs)codes.add(j.get(30,TimeUnit.SECONDS));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
      db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(c.user,new com.competitionpartner.modules.user.dto.GameConsentDtos.Update(1L,true)));
      assertFalse(consentService.save(c.user,new com.competitionpartner.modules.user.dto.GameConsentDtos.Update(1L,false)).useForMatching());
    }
    @Test void defaultReadDoesNotCreateAuthorizationAndCannotSelectAnotherOwner()throws Exception {
      var a=account();var b=account();var initial=data(a.send("GET",CONSENT,null,false,null));
      assertEquals(2,initial.size());assertEquals(0,initial.get("version").asLong());
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_matching_consents WHERE user_id=?",Integer.class,a.user));
      grant(a,true);assertFalse(data(b.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
      assertEquals(400,b.send("PUT",CONSENT+"?userId="+a.user,Map.of("expectedVersion",0,"useForMatching",false),true,null).statusCode());
      assertTrue(data(a.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void invalidVersionsAndMissingFieldsCannotCreateConsent()throws Exception {
      var c=account();
      for(Object version:List.of(-1,"0",0.5,"9223372036854775808"))
        assertEquals(400,c.send("PUT",CONSENT,Map.of("expectedVersion",version,"useForMatching",true),true,null).statusCode());
      assertEquals(400,c.send("PUT",CONSENT,Map.of("expectedVersion",0),true,null).statusCode());
      assertEquals(400,c.send("PUT",CONSENT,Map.of("useForMatching",true),true,null).statusCode());
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_matching_consents WHERE user_id=?",Integer.class,c.user));
    }
    @Test void previewUsesFrozenRequirementNotLaterPrivateDraft()throws Exception {
      var s=scenario();profile(s.viewer,"SELECTED",s.game);grant(s.viewer,true);
      db.update("UPDATE team_game_drafts SET game_id=? WHERE team_id=?",game(),s.team);
      assertEquals("PASS",check(s));
      assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());
      assertFalse(preview(s).get("message").asText().contains("条件不满足"));
    }
    @Test void staleOrUnauthorizedPreviewCannotReadPrivateIntent()throws Exception {
      var s=scenario();profile(s.viewer,"SELECTED",s.game);grant(s.viewer,true);clearInvocations(personal);
      String route="/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=";
      assertEquals(404,s.viewer.send("GET",route+3,null,false,null).statusCode());
      assertEquals(400,s.viewer.send("GET",route+4+"&actorId="+s.captain.user,null,false,null).statusCode());
      assertEquals(404,s.captain.send("GET",route+4,null,false,null).statusCode());
      verify(personal,never()).find(anyLong());verify(personal,never()).choices(anyLong());
    }
    @Test void existingMemberAndBlockGatesRunBeforeGameProfileRead()throws Exception {
      var s=scenario();profile(s.viewer,"SELECTED",s.game);grant(s.viewer,true);
      for(boolean reverse:List.of(false,true)) {
        long owner=reverse?s.captain.user:s.viewer.user,target=reverse?s.viewer.user:s.captain.user;
        db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,?)",owner,target,Timestamp.from(NOW));clearInvocations(personal);
        assertEquals(404,s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=4",null,false,null).statusCode());
        verify(personal,never()).find(anyLong());verify(personal,never()).choices(anyLong());
        db.update("DELETE FROM user_blocks WHERE owner_user_id=? AND target_user_id=?",owner,target);
      }
      member(s.viewer,s.team);clearInvocations(personal);
      assertEquals(404,s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=4",null,false,null).statusCode());
      verify(personal,never()).find(anyLong());verify(personal,never()).choices(anyLong());
    }
    @Test void inactiveAccountCannotGrantOrUseExistingConsent()throws Exception {
      var s=scenario();profile(s.viewer,"SELECTED",s.game);grant(s.viewer,true);
      db.update("UPDATE users SET status='DISABLED' WHERE id=?",s.viewer.user);clearInvocations(personal);
      assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(s.viewer.user,new com.competitionpartner.modules.user.dto.GameConsentDtos.Update(1L,true)));
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_matching_consents c JOIN users u ON u.id=c.user_id WHERE c.user_id=? AND c.use_for_matching=TRUE AND u.status='ACTIVE'",Integer.class,s.viewer.user));
      assertThrows(com.competitionpartner.common.ApiException.class,()->preparation.prepare(s.viewer.user,s.team,s.submission,"DEV"));
      verify(personal,never()).find(anyLong());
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
            db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions s ON s.id=e.submission_id WHERE s.scope_id=?",scope);
            db.update("DELETE FROM team_position_events WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM notifications WHERE scope_id=?",scope);db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);
            db.update("DELETE FROM team_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);
            db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.team_id IN ("+teams+")");db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_recruitment_submissions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_draft_events WHERE team_id IN ("+teams+")");db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+teams+")");db.update("DELETE FROM team_positions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_revisions WHERE team_id IN ("+teams+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
            db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);db.update("DELETE FROM competition_scopes WHERE id=?",scope);db.update("DELETE FROM competition_events WHERE id=?",event);db.update("DELETE FROM competition_series WHERE id=?",series);
        }
        for(long user:users){db.update("DELETE FROM user_game_choices WHERE user_id=?",user);db.update("DELETE FROM user_game_preferences WHERE user_id=?",user);db.update("DELETE FROM user_game_matching_consents WHERE user_id=?",user);}for(long game:gameIds)db.update("DELETE FROM matching_games WHERE id=?",game);
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}


}
