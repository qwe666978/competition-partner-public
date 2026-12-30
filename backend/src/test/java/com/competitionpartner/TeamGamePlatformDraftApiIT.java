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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class TeamGamePlatformDraftApiIT {
    final List<Long> platformIds=new ArrayList<>();
    String path(long team){return "/me/teams/"+team+"/game-platform-draft";}
    long platform(){long id=insert("INSERT INTO matching_game_platforms(game_id,code,name,enabled,version,created_at,updated_at) VALUES(?,?,'合成游戏',TRUE,1,?,?)",parentGame,"T_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));platformIds.add(id);return id;}
    Map<String,Object> platformBody(long version,Long id){var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",version);b.put("mode",id==null?"UNKNOWN":"SELECTED");b.put("platformId",id==null?null:id.toString());return b;}
    JsonNode draft(Client c,long team)throws Exception{return data(c.send("GET",path(team),null,false,null));}
    @Test void freezesProjectAndNameWithoutReadingPersonalIntent()throws Exception{
      var c=account();long t=prepared(c),s=platform();assertEquals("UNKNOWN",draft(c,t).get("gamePlatformRequirement").get("mode").asText());
      data(c.send("PUT",path(t),platformBody(2,s),true,key()));long id=submitAt(c,t,3).get("id").asLong();
      db.update("UPDATE matching_game_platforms SET name='合成改名' WHERE id=?",s);
      assertEquals("合成游戏",snapshot(c,t,id).get("gamePlatformRequirement").get("platform").get("name").asText());
      assertEquals("合成改名",draft(c,t).get("gamePlatformRequirement").get("platform").get("name").asText());
      approve(account("MODERATOR"),id);db.update("UPDATE matching_game_platforms SET enabled=FALSE WHERE id=?",s);
      assertEquals("APPROVED",snapshot(c,t,id).get("state").asText());assertEquals(id,db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,t));
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void disabledDraftCannotSubmitAndDisabledSnapshotCannotApprove()throws Exception{
      var c=account();long t=prepared(c),s=platform();data(c.send("PUT",path(t),platformBody(2,s),true,key()));db.update("UPDATE matching_game_platforms SET enabled=FALSE WHERE id=?",s);
      assertFalse(draft(c,t).get("gamePlatformRequirement").get("platform").get("enabled").asBoolean());
      assertEquals(409,c.send("POST",submissions(t),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode());
      assertEquals(0,count("team_recruitment_submissions",t));db.update("UPDATE matching_game_platforms SET enabled=TRUE WHERE id=?",s);
      long id=submitAt(c,t,3).get("id").asLong();var r=account("MODERATOR");data(r.send("POST","/admin/team-recruitment-submissions/"+id+"/claim",Map.of("expectedVersion",1),true,key()));db.update("UPDATE matching_game_platforms SET enabled=FALSE WHERE id=?",s);
      var check=data(r.send("GET","/admin/team-recruitment-submissions/"+id+"/readiness",null,false,null));assertFalse(check.get("automaticChecksPassed").asBoolean());assertTrue(check.get("issues").toString().contains("GAME_PLATFORM_UNAVAILABLE"));
      assertEquals(409,r.send("POST","/admin/team-recruitment-submissions/"+id+"/approve",Map.of("expectedVersion",2,"reason","合成","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key()).statusCode());
      assertEquals("PENDING",snapshot(c,t,id).get("state").asText());
    }
    @Test void replayAndClearingDoNotOverwriteLaterState()throws Exception{
      var c=account();long t=prepared(c),s=platform();String k=key();var body=platformBody(2,s);var first=data(c.send("PUT",path(t),body,true,k));
      data(c.send("PUT",path(t),platformBody(3,null),true,key()));assertEquals(first,data(c.send("PUT",path(t),body,true,k)));
      assertEquals("UNKNOWN",draft(c,t).get("gamePlatformRequirement").get("mode").asText());
      assertEquals(409,c.send("PUT",path(t),platformBody(2,null),true,k).statusCode());
      assertEquals(409,c.send("PUT",path(t),body,true,key()).statusCode());
    }
    @Test void permissionsTypesAndDomainAreChecked()throws Exception{
      var c=account();long t=prepared(c),s=platform();var other=account("ADMIN");assertEquals(404,other.send("GET",path(t),null,false,null).statusCode());
      assertEquals(403,c.send("PUT",path(t),platformBody(2,s),false,key()).statusCode());
      assertEquals(400,c.send("GET",path(t)+"?actorId="+c.user,null,false,null).statusCode());
      assertEquals(400,c.send("PUT",path(t),Map.of("expectedVersion","2","mode","SELECTED","platformId",Long.toString(s)),true,key()).statusCode());
      assertEquals(400,c.send("PUT",path(t),Map.of("expectedVersion",2,"mode","UNKNOWN","platformId",Long.toString(s)),true,key()).statusCode());
      db.update("UPDATE competition_revisions SET category_code='TECHNOLOGY' WHERE id=?",revision);
      assertEquals(400,c.send("PUT",path(t),platformBody(2,s),true,key()).statusCode());
    }
    @Test void concurrentSavesHaveOneWinnerAndNotificationFailureRollsBack()throws Exception{
      var c=account();long t=prepared(c),s=platform();var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
      try{var jobs=new ArrayList<Future<Integer>>();for(int i=0;i<2;i++)jobs.add(pool.submit(()->{ready.countDown();go.await();return c.send("PUT",path(t),platformBody(2,s),true,key()).statusCode();}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var codes=new ArrayList<Integer>();for(var j:jobs)codes.add(j.get(30,TimeUnit.SECONDS));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
      NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
      doThrow(new IllegalStateException("synthetic notification failure")).doCallRealMethod().when(target).publishTeamDraft(c.user,scope,revision,t,4);
      assertEquals(500,c.send("PUT",path(t),platformBody(3,null),true,key()).statusCode());
      assertEquals(3,draft(c,t).get("teamVersion").asLong());assertEquals("SELECTED",draft(c,t).get("gamePlatformRequirement").get("mode").asText());
    }
    @Test void unknownIsNotInferredAndOldSubmissionsRemainUnknown()throws Exception{
      var c=account();long t=prepared(c);long id=submitAt(c,t,2).get("id").asLong();
      assertEquals("UNKNOWN",snapshot(c,t,id).get("gamePlatformRequirement").get("mode").asText());
      assertTrue(snapshot(c,t,id).get("gamePlatformRequirement").get("platform").isNull());
      assertEquals(0,count("team_game_platform_drafts",t));assertEquals(0,count("team_submission_game_platforms",t));
      approve(account("MODERATOR"),id);
    }
    @Test void disabledChoiceCanBeReadAndClearedButNotSavedAgain()throws Exception{
      var c=account();long t=prepared(c),g=platform();data(c.send("PUT",path(t),platformBody(2,g),true,key()));
      db.update("UPDATE matching_game_platforms SET enabled=FALSE WHERE id=?",g);
      assertFalse(draft(c,t).get("gamePlatformRequirement").get("platform").get("enabled").asBoolean());
      assertEquals(409,c.send("PUT",path(t),platformBody(3,g),true,key()).statusCode());
      data(c.send("PUT",path(t),platformBody(3,null),true,key()));
      assertEquals("UNKNOWN",draft(c,t).get("gamePlatformRequirement").get("mode").asText());assertEquals(0,count("team_game_platform_drafts",t));
    }
    @Test void membersAndAdminsCannotReadOrWriteAnotherCaptainsDraft()throws Exception{
      var c=account();long t=prepared(c),g=platform();var m=account();member(m,t);var admin=account("ADMIN");
      for(var actor:List.of(m,admin)){
        assertEquals(404,actor.send("GET",path(t),null,false,null).statusCode());
        assertEquals(404,actor.send("PUT",path(t),platformBody(2,g),true,key()).statusCode());
      }
      assertEquals(0,count("team_game_platform_drafts",t));
    }
    @Test void pendingReviewCannotBeEditedAndReviewerReadsFixedGame()throws Exception{
      var c=account();long t=prepared(c),g=platform();data(c.send("PUT",path(t),platformBody(2,g),true,key()));long id=submitAt(c,t,3).get("id").asLong();
      assertEquals(409,c.send("PUT",path(t),platformBody(4,null),true,key()).statusCode());
      var r=account("MODERATOR");String task="/admin/team-recruitment-submissions/"+id;
      data(r.send("POST",task+"/claim",Map.of("expectedVersion",1),true,key()));
      db.update("UPDATE matching_game_platforms SET name='已变更的当前词典名' WHERE id=?",g);
      assertEquals("合成游戏",data(r.send("GET",task,null,false,null)).get("snapshot").get("gamePlatformRequirement").get("platform").get("name").asText());
      assertEquals(404,account("ADMIN").send("GET",task,null,false,null).statusCode());
    }
    @Test void malformedPayloadAndIdentityCannotChangeVersion()throws Exception{
      var c=account();long t=prepared(c),g=platform();
      for(Object value:List.of(g,"01","0","-1","9223372036854775808",true))assertEquals(400,c.send("PUT",path(t),Map.of("expectedVersion",2,"mode","SELECTED","platformId",value),true,key()).statusCode());
      for(Object value:List.of(0,-1,2.5,"2",true))assertEquals(400,c.send("PUT",path(t),Map.of("expectedVersion",value,"mode","UNKNOWN"),true,key()).statusCode());
      assertEquals(400,c.send("PUT",path(t),Map.of("expectedVersion",2,"mode","SELECTED"),true,key()).statusCode());
      assertEquals(400,c.send("PUT",path(t),Map.of("expectedVersion",2,"mode","UNKNOWN","actorId",c.user),true,key()).statusCode());
      assertEquals(400,c.send("PUT",path(t),platformBody(2,g),true,null).statusCode());
      assertEquals(2,draft(c,t).get("teamVersion").asLong());assertEquals(0,count("team_game_platform_drafts",t));
    }
    @Test void snapshotAndVersionRollbackWhenSubmissionNotificationFails()throws Exception{
      var c=account();long t=prepared(c),g=platform();data(c.send("PUT",path(t),platformBody(2,g),true,key()));
      NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);
      doThrow(new IllegalStateException("synthetic snapshot transaction failure")).when(target).publishTeamSubmission(eq(c.user),eq(scope),eq(revision),eq(t),anyLong(),eq("PENDING"));
      assertEquals(500,c.send("POST",submissions(t),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode());
      assertEquals(0,count("team_recruitment_submissions",t));assertEquals(0,count("team_submission_game_platforms",t));
      assertEquals(3,draft(c,t).get("teamVersion").asLong());assertEquals("SELECTED",draft(c,t).get("gamePlatformRequirement").get("mode").asText());
    }
    @Test void databaseEnforcesGameAndSubmissionTeamReferences()throws Exception{
      var c=account();long t=prepared(c),g=platform();long id=submitAt(c,t,2).get("id").asLong();long other=prepared(account());
      assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("INSERT INTO team_game_platform_drafts(team_id,game_id,platform_id) VALUES(?,?,?)",other,parentGame,Long.MAX_VALUE));
      assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("INSERT INTO team_submission_game_platforms(submission_id,team_id,game_id,platform_id,code,name) VALUES(?,?,?,?,'SYNTHETIC','仅验证约束')",id,other,parentGame,g));
      assertEquals(0,count("team_game_platform_drafts",other));assertEquals(0,count("team_submission_game_platforms",other));
    }
    @Test void uncommittedGameDisableBlocksSaveThenRejectsWithoutPartialDraft()throws Exception{
      var c=account();long t=prepared(c),g=platform();var reached=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
      var sql=statements.getMapper(com.competitionpartner.modules.matching.mapper.GamePlatformMapper.class);assertNotSame(platformMapper,sql);
      doAnswer(call->{reached.countDown();return sql.selectionLock(call.getArgument(0,Long.class),call.getArgument(1,Long.class));}).when(platformMapper).selectionLock(parentGame,g);
      try(var connection=datasource.getConnection()){
        connection.setAutoCommit(false);
        try(var update=connection.prepareStatement("UPDATE matching_game_platforms SET enabled=FALSE WHERE id=?")){update.setLong(1,g);update.executeUpdate();}
        var pending=pool.submit(()->c.send("PUT",path(t),platformBody(2,g),true,key()).statusCode());
        try{assertTrue(reached.await(10,TimeUnit.SECONDS),"HTTP must reach the real locking read before asserting it waits");assertThrows(TimeoutException.class,()->pending.get(250,TimeUnit.MILLISECONDS));}finally{connection.commit();}
        assertEquals(409,pending.get(20,TimeUnit.SECONDS));
        assertEquals(2,draft(c,t).get("teamVersion").asLong());assertEquals(0,count("team_game_platform_drafts",t));
      }finally{pool.shutdownNow();}
    }
    @Test void gameChangeRequiresExplicitClearAndCannotRebindChild()throws Exception{
      var c=account();long t=prepared(c),p=platform();data(c.send("PUT",path(t),platformBody(2,p),true,key()));
      String gamePath="/me/teams/"+t+"/game-draft";
      var cleared=new LinkedHashMap<String,Object>();cleared.put("expectedVersion",3);cleared.put("mode","UNKNOWN");cleared.put("gameId",null);
      assertEquals(409,c.send("PUT",gamePath,cleared,true,key()).statusCode());
      assertEquals(3,draft(c,t).get("teamVersion").asLong());assertEquals(parentGame,db.queryForObject("SELECT game_id FROM team_game_drafts WHERE team_id=?",Long.class,t));
      assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("DELETE FROM team_game_drafts WHERE team_id=?",t));
      data(c.send("PUT",path(t),platformBody(3,null),true,key()));cleared.put("expectedVersion",4);
      data(c.send("PUT",gamePath,cleared,true,key()));assertEquals(5,draft(c,t).get("teamVersion").asLong());
      assertEquals(0,count("team_game_drafts",t));assertEquals(0,count("team_game_platform_drafts",t));
    }
    @Test void sameGameAndReplayKeepChildButDifferentGameRequiresClear()throws Exception{
      var c=account();long t=prepared(c),p=platform();data(c.send("PUT",path(t),platformBody(2,p),true,key()));
      String route="/me/teams/"+t+"/game-draft",operation=key();
      var same=Map.of("expectedVersion",3,"mode","SELECTED","gameId",Long.toString(parentGame));
      var receipt=data(c.send("PUT",route,same,true,operation));assertEquals(4,receipt.get("version").asLong());
      assertEquals(p,draft(c,t).get("gamePlatformRequirement").get("platform").get("id").asLong());
      assertEquals(receipt,data(c.send("PUT",route,same,true,operation)));assertEquals(4,draft(c,t).get("teamVersion").asLong());
      long other=insert("INSERT INTO matching_games(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成改选游戏',TRUE,1,?,?)","C_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));
      try{
        assertEquals(409,c.send("PUT",route,Map.of("expectedVersion",4,"mode","SELECTED","gameId",Long.toString(other)),true,key()).statusCode());
        data(c.send("PUT",path(t),platformBody(4,null),true,key()));
        data(c.send("PUT",route,Map.of("expectedVersion",5,"mode","SELECTED","gameId",Long.toString(other)),true,key()));
        assertEquals(6,draft(c,t).get("teamVersion").asLong());assertEquals("UNKNOWN",draft(c,t).get("gamePlatformRequirement").get("mode").asText());
      }finally{db.update("UPDATE team_game_drafts SET game_id=? WHERE team_id=?",parentGame,t);db.update("DELETE FROM matching_games WHERE id=?",other);}
    }
    @Test void absentParentAndForeignPlatformsAreRejectedWithoutWrites()throws Exception{
      var c=account();long t=prepared(c),p=platform();db.update("DELETE FROM team_game_drafts WHERE team_id=?",t);
      assertEquals(409,c.send("PUT",path(t),platformBody(2,p),true,key()).statusCode());
      db.update("INSERT INTO team_game_drafts(team_id,game_id) VALUES(?,?)",t,parentGame);
      long other=insert("INSERT INTO matching_games(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成其他游戏',TRUE,1,?,?)","F_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));
      try{
        db.update("UPDATE team_game_drafts SET game_id=? WHERE team_id=?",other,t);
        assertEquals(409,c.send("PUT",path(t),platformBody(2,p),true,key()).statusCode());
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("INSERT INTO team_game_platform_drafts(team_id,game_id,platform_id) VALUES(?,?,?)",t,parentGame,p));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("INSERT INTO team_game_platform_drafts(team_id,game_id,platform_id) VALUES(?,?,?)",t,other,p));
        assertEquals(2,draft(c,t).get("teamVersion").asLong());assertEquals(0,count("team_game_platform_drafts",t));
      }finally{db.update("UPDATE team_game_drafts SET game_id=? WHERE team_id=?",parentGame,t);db.update("DELETE FROM matching_games WHERE id=?",other);}
    }
    @Test void parentDisableCanBeReadAndChildClearedWithoutClearingGame()throws Exception{
      var c=account();long t=prepared(c),p=platform();data(c.send("PUT",path(t),platformBody(2,p),true,key()));
      db.update("UPDATE matching_games SET enabled=FALSE WHERE id=?",parentGame);
      assertFalse(draft(c,t).get("gamePlatformRequirement").get("platform").get("enabled").asBoolean());
      assertEquals(409,c.send("PUT",path(t),platformBody(3,p),true,key()).statusCode());
      assertEquals(409,c.send("POST",submissions(t),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode());
      data(c.send("PUT",path(t),platformBody(3,null),true,key()));
      assertEquals(parentGame,db.queryForObject("SELECT game_id FROM team_game_drafts WHERE team_id=?",Long.class,t));
      assertEquals("UNKNOWN",draft(c,t).get("gamePlatformRequirement").get("mode").asText());
    }
    @Test void snapshotCannotReferenceAnotherGameEvenWithValidPlatform()throws Exception{
      var c=account();long t=prepared(c),p=platform();long id=submitAt(c,t,2).get("id").asLong();
      long other=insert("INSERT INTO matching_games(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成其他游戏',TRUE,1,?,?)","F_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));
      long platform=insert("INSERT INTO matching_game_platforms(game_id,code,name,enabled,version,created_at,updated_at) VALUES(?,'OTHER','合成其他平台',TRUE,1,?,?)",other,Timestamp.from(NOW),Timestamp.from(NOW));
      try{assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("INSERT INTO team_submission_game_platforms(submission_id,team_id,game_id,platform_id,code,name) VALUES(?,?,?,?,'SYNTHETIC','错误归属')",id,t,other,platform));assertEquals(0,count("team_submission_game_platforms",t));}
      finally{db.update("DELETE FROM matching_game_platforms WHERE id=?",platform);db.update("DELETE FROM matching_games WHERE id=?",other);}
      assertNotEquals(p,platform);
    }
    @Test void guestAndExtraIdentityOrGrantFieldsNeverExposeOrWriteDraft()throws Exception{
      var owner=account();long t=prepared(owner);var guest=new Client();
      assertEquals(401,guest.send("GET",path(t),null,false,null).statusCode());
      assertEquals(400,owner.send("GET",path(t)+"?page=1",null,false,null).statusCode());
      for(String field:List.of("userId","role","useForMatching","gameId")){
        var b=platformBody(2,null);b.put(field,"1");assertEquals(400,owner.send("PUT",path(t),b,true,key()).statusCode());
      }
      assertEquals(2,draft(owner,t).get("teamVersion").asLong());assertEquals(0,count("team_game_platform_drafts",t));
    }
    String recruitment(long team){return "/me/teams/"+team+"/recruitment-draft";}
    String submissions(long team){return "/me/teams/"+team+"/recruitment-submissions";}
    Map<String,Object> recruitmentBody(){return new LinkedHashMap<>(Map.of("expectedVersion",1,"content",body(),"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(Map.of("code","DEV","title","开发","targetCount",3,"skills",List.of()))));}
    long prepared(Client c)throws Exception{long team=create(c);data(c.send("PUT",recruitment(team),recruitmentBody(),true,key()));db.update("INSERT INTO team_game_drafts(team_id,game_id) VALUES(?,?)",team,parentGame);return team;}
    JsonNode submitAt(Client c,long team,long version)throws Exception{return data(c.send("POST",submissions(team),Map.of("expectedVersion",version,"eligibilityAcknowledged",true),true,key()));}
    JsonNode snapshot(Client c,long team,long id)throws Exception{return data(c.send("GET",submissions(team)+"/"+id,null,false,null));}
    int count(String table,long team){return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE team_id=?",Integer.class,team);}
    long member(Client user,long team){long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,team);long member=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at,position_id) VALUES(?,?,?,'MEMBER',?,?)",team,scope,user.user,Timestamp.from(NOW),position);db.update("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) VALUES(?,?,?,?)",scope,user.user,team,member);return member;}
    JsonNode approve(Client reviewer,long id)throws Exception{data(reviewer.send("POST","/admin/team-recruitment-submissions/"+id+"/claim",Map.of("expectedVersion",1),true,key()));return data(reviewer.send("POST","/admin/team-recruitment-submissions/"+id+"/approve",Map.of("expectedVersion",2,"reason","自动化独立审核夹具，非人工核验","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key()));}
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired javax.sql.DataSource datasource;
    @Autowired org.mybatis.spring.SqlSessionTemplate statements;
    @MockitoSpyBean com.competitionpartner.modules.matching.mapper.GamePlatformMapper platformMapper;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notifications;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    long series,event,scope,revision,parentGame;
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
        parentGame=insert("INSERT INTO matching_games(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成父游戏',TRUE,1,?,?)","P_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));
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
        for(long game:platformIds)db.update("DELETE FROM matching_game_platforms WHERE id=?",game);
        if(parentGame!=0)db.update("DELETE FROM matching_games WHERE id=?",parentGame);
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}

}
