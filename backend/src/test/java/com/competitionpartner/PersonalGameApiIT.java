package com.competitionpartner;

import java.net.*;
import java.net.http.*;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
 "app.personal-game.reads-per-minute=1000","app.personal-game.writes-per-minute=1000","app.game-catalog.reads-per-minute=1000","app.game-catalog.writes-per-minute=1000"})
class PersonalGameApiIT {
    static final String PASSWORD="Synthetic-game-preference-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource datasource;
    @Autowired org.mybatis.spring.SqlSessionTemplate statements;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.competitionpartner.modules.user.mapper.PersonalGameMapper mapper;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.competitionpartner.modules.matching.mapper.GameCatalogMapper gameMapper;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    @BeforeEach void isolated()throws Exception{assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));try(Connection c=datasource.getConnection()){assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}}
    final List<Long> gameIds=new ArrayList<>();
    @AfterEach void cleanup(){for(long user:users){db.update("DELETE FROM user_game_choices WHERE user_id=?",user);db.update("DELETE FROM user_game_preferences WHERE user_id=?",user);}for(long gameId:gameIds){db.update("DELETE FROM matching_game_events WHERE game_id=?",gameId);db.update("DELETE FROM matching_games WHERE id=?",gameId);}for(long user:users){db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}users.clear();}
    final class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        String csrf;String email;long user;
        HttpResponse<String> send(String method,String path,Object body,boolean token)throws Exception {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(java.time.Duration.ofSeconds(20));
            if(token && csrf!=null)request.header("X-CSRF-TOKEN",csrf);
            if(body!=null)request.header("Content-Type","application/json");
            return http.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        void token()throws Exception{csrf=data(send("GET","/auth/csrf",null,false)).get("token").asText();}
    }
    Client account()throws Exception{
        var c=new Client();c.token();c.email="game-preference-"+UUID.randomUUID()+"@example.invalid";
        var registered=c.send("POST","/auth/register",Map.of("email",c.email,"password",PASSWORD,"nickname","合成游戏词典测试用户","ageBand","ADULT"),true);
        assertEquals(201,registered.statusCode(),registered.body());c.user=json.readTree(registered.body()).get("data").get("id").asLong();users.add(c.user);
        assertEquals(200,c.send("POST","/auth/login",Map.of("email",c.email,"password",PASSWORD),true).statusCode());c.token();return c;
    }

    Client admin()throws Exception{var c=account();db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",c.user);data(c.send("POST","/auth/login",Map.of("email",c.email,"password",PASSWORD),true));c.token();return c;}
    JsonNode data(HttpResponse<String> r){assertTrue(r.statusCode()==200 || r.statusCode()==201,r.body());return json.readTree(r.body()).get("data");}
    Map<String,Object> input(String code,String name){return Map.of("code",code,"name",name,"reason","合成词典测试，非正式游戏资料");}
    JsonNode create(Client admin,String code,String name)throws Exception{var r=data(admin.send("POST","/admin/matching-games",input(code,name),true));gameIds.add(r.get("id").asLong());return r;}
    JsonNode create(Client admin)throws Exception{return create(admin,"S_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT),"合成游戏");}
    Map<String,Object> state(long version,boolean enabled){return Map.of("expectedVersion",version,"enabled",enabled,"reason","合成启停操作，非人工核验完成");}
    String route(long id){return "/admin/matching-games/"+id+"/state";}

    Set<String> fields(JsonNode n){var names=new HashSet<String>();n.properties().forEach(e->names.add(e.getKey()));return names;}
    @Autowired com.competitionpartner.modules.user.service.PersonalGameService preferences;
    static final String PATH="/me/game-preference";
    Map<String,Object> save(long v,String mode,List<String> ids){return Map.of("expectedVersion",v,"mode",mode,"gameIds",ids);}
    String enabled(Client admin)throws Exception{var row=create(admin);data(admin.send("PUT",route(row.get("id").asLong()),state(1,true),true));return row.get("id").asText();}
    @Test void privateLifecycleDoesNotGrantMatchingOrPublicAccess()throws Exception{
      var a=admin();String game=enabled(a);var u=account();var initial=data(u.send("GET",PATH,null,false));assertEquals("UNKNOWN",initial.get("mode").asText());assertEquals(0,initial.get("version").asLong());
      var selected=data(u.send("PUT",PATH,save(0,"SELECTED",List.of(game)),true));assertEquals(Set.of("version","mode","games"),fields(selected));assertEquals(game,selected.get("games").get(0).get("id").asText());
      assertEquals("UNKNOWN",data(a.send("GET",PATH,null,false)).get("mode").asText());
      assertEquals("NONE",data(u.send("PUT",PATH,save(1,"NONE",List.of()),true)).get("mode").asText());
      assertEquals("UNKNOWN",data(u.send("PUT",PATH,save(2,"UNKNOWN",List.of()),true)).get("mode").asText());
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_matching_consents WHERE user_id=?",Integer.class,u.user));
    }
    @Test void csrfIdentityAndStrictInputProtectPrivateData()throws Exception{
      var u=account();var guest=new Client();assertEquals(401,guest.send("GET",PATH,null,false).statusCode());
      assertEquals(403,u.send("PUT",PATH,save(0,"NONE",List.of()),false).statusCode());
      assertEquals(400,u.send("GET",PATH+"?userId="+u.user,null,false).statusCode());
      var forged=new HashMap<String,Object>(save(0,"NONE",List.of()));forged.put("useForMatching",true);assertEquals(400,u.send("PUT",PATH,forged,true).statusCode());
      for(Object v:List.of("0",0.5,-1)){assertEquals(400,u.send("PUT",PATH,Map.of("expectedVersion",v,"mode","NONE","gameIds",List.of()),true).statusCode());}
      assertEquals(400,u.send("PUT",PATH,save(0,"SELECTED",List.of()),true).statusCode());
      assertEquals(400,u.send("PUT",PATH,save(0,"NONE",List.of("1")),true).statusCode());
      assertEquals(400,u.send("PUT",PATH,save(0,"SELECTED",List.of("1","1")),true).statusCode());
      assertEquals(400,u.send("PUT",PATH,save(0,"SELECTED",List.of("1","2","3","4","5","6")),true).statusCode());
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_preferences WHERE user_id=?",Integer.class,u.user));
    }
    @Test void disabledChoicesRemainPrivateAndCanBeCleared()throws Exception{
      var a=admin();String game=enabled(a);var u=account();data(u.send("PUT",PATH,save(0,"SELECTED",List.of(game)),true));
      data(a.send("PUT",route(Long.parseLong(game)),state(2,false),true));
      assertFalse(data(u.send("GET",PATH,null,false)).get("games").get(0).get("enabled").asBoolean());
      assertEquals(409,u.send("PUT",PATH,save(1,"SELECTED",List.of(game)),true).statusCode());
      assertEquals(409,u.send("PUT",PATH,save(1,"SELECTED",List.of(Long.toString(Long.MAX_VALUE))),true).statusCode());
      data(u.send("PUT",PATH,save(1,"NONE",List.of()),true));
    }
    @Test void retriesAndConcurrentInitialSavesDoNotDuplicate()throws Exception{
      var u=account();var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
      try{var x=pool.submit(()->{go.await();return u.send("PUT",PATH,save(0,"NONE",List.of()),true).statusCode();});var y=pool.submit(()->{go.await();return u.send("PUT",PATH,save(0,"UNKNOWN",List.of()),true).statusCode();});go.countDown();var codes=new ArrayList<>(List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
      assertEquals(409,u.send("PUT",PATH,save(0,"NONE",List.of()),true).statusCode());assertEquals(1,db.queryForObject("SELECT version FROM user_game_preferences WHERE user_id=?",Integer.class,u.user));
    }
    @Test void choiceInsertFailureRollsBackVersionAndOldSelection()throws Exception{
      var a=admin();String first=enabled(a),second=enabled(a);var u=account();data(u.send("PUT",PATH,save(0,"SELECTED",List.of(first)),true));
      org.mockito.Mockito.doThrow(new IllegalStateException("synthetic choice failure")).when(mapper).add(org.mockito.ArgumentMatchers.eq(u.user),org.mockito.ArgumentMatchers.anyLong());
      assertThrows(IllegalStateException.class,()->preferences.save(u.user,new com.competitionpartner.modules.user.dto.PersonalGameDtos.Update(1L,com.competitionpartner.modules.user.dto.PersonalGameDtos.Mode.SELECTED,List.of(second))));
      var current=data(u.send("GET",PATH,null,false));assertEquals(1,current.get("version").asLong());assertEquals(first,current.get("games").get(0).get("id").asText());
    }
    @Test void exactlyFiveChoicesAreSortedWithoutExposingOtherUsers()throws Exception{
      var a=admin();var ids=new ArrayList<String>();for(int i=0;i<5;i++)ids.add(enabled(a));var u=account();
      var reversed=new ArrayList<>(ids);Collections.reverse(reversed);var result=data(u.send("PUT",PATH,save(0,"SELECTED",reversed),true));
      var actual=new ArrayList<String>();result.get("games").forEach(s->actual.add(s.get("id").asText()));assertEquals(ids,actual);
      assertEquals(0,data(a.send("GET",PATH,null,false)).get("games").size());
    }
    @Test void foreignActorFieldsAndPathsCannotReadOrChangeAnotherUser()throws Exception{
      var a=admin();String game=enabled(a);var u=account();data(u.send("PUT",PATH,save(0,"SELECTED",List.of(game)),true));
      for(String key:List.of("userId","actorId","roles","displaySummary","discoverable")){
        var forged=new HashMap<String,Object>(save(0,"NONE",List.of()));forged.put(key,Long.toString(u.user));
        assertEquals(400,a.send("PUT",PATH,forged,true).statusCode());
      }
      assertEquals(400,a.send("GET",PATH+"?userId="+u.user,null,false).statusCode());
      assertEquals(404,a.send("GET",PATH+"/"+u.user,null,false).statusCode());
      assertEquals(0,data(a.send("GET",PATH,null,false)).get("games").size());
      assertEquals(game,data(u.send("GET",PATH,null,false)).get("games").get(0).get("id").asText());
    }
    @Test void jsonTypesAndModesAreNotSilentlyCoerced()throws Exception{
      var u=account();
      for(Object mode:List.of(1,true,"none","ANY"))assertEquals(400,u.send("PUT",PATH,Map.of("expectedVersion",0,"mode",mode,"gameIds",List.of()),true).statusCode());
      for(Object id:List.of(1,1.5,true,"01","0","-1","9223372036854775808"))
        assertEquals(400,u.send("PUT",PATH,Map.of("expectedVersion",0,"mode","SELECTED","gameIds",List.of(id)),true).statusCode());
      assertEquals(400,u.send("PUT",PATH+"?confirm=true",save(0,"NONE",List.of()),true).statusCode());
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_preferences WHERE user_id=?",Integer.class,u.user));
    }
    @Test void disabledAccountAndRevokedSessionCannotReadPrivateChoices()throws Exception{
      var u=account();data(u.send("PUT",PATH,save(0,"NONE",List.of()),true));
      db.update("UPDATE users SET status='DISABLED' WHERE id=?",u.user);
      assertEquals(401,u.send("GET",PATH,null,false).statusCode());
      assertEquals(401,assertThrows(com.competitionpartner.common.ApiException.class,()->preferences.read(u.user)).status().value());
      var second=account();db.update("UPDATE users SET security_version=security_version+1 WHERE id=?",second.user);
      assertEquals(401,second.send("GET",PATH,null,false).statusCode());
    }
    @Test void catalogRenameAndReenableDoNotRewritePrivateModeOrVersion()throws Exception{
      var a=admin();String game=enabled(a);var u=account();data(u.send("PUT",PATH,save(0,"SELECTED",List.of(game)),true));
      data(a.send("PUT",route(Long.parseLong(game)),state(2,false),true));
      data(a.send("PUT","/admin/matching-games/"+game+"/name",Map.of("expectedVersion",3,"name","合成新名","reason","合成核对"),true));
      var current=data(u.send("GET",PATH,null,false));assertEquals(1,current.get("version").asLong());assertEquals("合成新名",current.get("games").get(0).get("name").asText());assertFalse(current.get("games").get(0).get("enabled").asBoolean());
      data(a.send("PUT",route(Long.parseLong(game)),state(4,true),true));
      current=data(u.send("GET",PATH,null,false));assertEquals(1,current.get("version").asLong());assertEquals("SELECTED",current.get("mode").asText());assertTrue(current.get("games").get(0).get("enabled").asBoolean());
      assertEquals(Set.of("id","code","name","enabled"),fields(current.get("games").get(0)));
    }
    @Test void concurrentUpdatesCommitOneWholeSelection()throws Exception{
      var a=admin();String first=enabled(a),second=enabled(a);var u=account();data(u.send("PUT",PATH,save(0,"NONE",List.of()),true));
      var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
      try{
        var x=pool.submit(()->{go.await();return u.send("PUT",PATH,save(1,"SELECTED",List.of(first)),true).statusCode();});
        var y=pool.submit(()->{go.await();return u.send("PUT",PATH,save(1,"SELECTED",List.of(second)),true).statusCode();});go.countDown();
        int left=x.get(30,TimeUnit.SECONDS),right=y.get(30,TimeUnit.SECONDS);assertEquals(Set.of(200,409),Set.of(left,right));
        var current=data(u.send("GET",PATH,null,false));assertEquals(2,current.get("version").asLong());assertEquals(1,current.get("games").size());assertEquals(left==200?first:second,current.get("games").get(0).get("id").asText());
      }finally{pool.shutdownNow();}
    }
    @Test void realForeignKeyFailureRollsBackReplacementAndVersion()throws Exception{
      var a=admin();String first=enabled(a),second=enabled(a);var u=account();data(u.send("PUT",PATH,save(0,"SELECTED",List.of(first)),true));
      org.mockito.Mockito.doAnswer(call->{db.update("INSERT INTO user_game_choices(user_id,game_id) VALUES(?,?)",u.user,Long.MAX_VALUE);return null;}).when(mapper).add(org.mockito.ArgumentMatchers.eq(u.user),org.mockito.ArgumentMatchers.anyLong());
      assertThrows(DataAccessException.class,()->preferences.save(u.user,new com.competitionpartner.modules.user.dto.PersonalGameDtos.Update(1L,com.competitionpartner.modules.user.dto.PersonalGameDtos.Mode.SELECTED,List.of(second))));
      var current=data(u.send("GET",PATH,null,false));assertEquals(1,current.get("version").asLong());assertEquals(first,current.get("games").get(0).get("id").asText());
    }
    @Test void gameDisableLockIsObservedBeforeSaving()throws Exception{
      var a=admin();String game=enabled(a);var u=account();var pool=Executors.newSingleThreadExecutor();
      var reachedLock=new CountDownLatch(1);
      // A fresh MyBatis proxy executes the actual mapped SQL in the request transaction.
      // callRealMethod() on a Mockito-wrapped mapper proxy is not that SQL delegate.
      var actualGameMapper=statements.getMapper(com.competitionpartner.modules.matching.mapper.GameCatalogMapper.class);
      assertNotSame(gameMapper,actualGameMapper);
      org.mockito.Mockito.doAnswer(call->{reachedLock.countDown();return actualGameMapper.selectionLock(call.getArgument(0,Long.class));}).when(gameMapper).selectionLock(Long.parseLong(game));
      try(var connection=datasource.getConnection()){
        connection.setAutoCommit(false);
        try(var update=connection.prepareStatement("UPDATE matching_games SET enabled=FALSE WHERE id=?")){update.setLong(1,Long.parseLong(game));update.executeUpdate();}
        var pending=pool.submit(()->u.send("PUT",PATH,save(0,"SELECTED",List.of(game)),true).statusCode());
        try{assertTrue(reachedLock.await(10,TimeUnit.SECONDS),"HTTP save must reach the game locking read before checking that it waits");assertThrows(TimeoutException.class,()->pending.get(250,TimeUnit.MILLISECONDS));}finally{connection.commit();}
        assertEquals(409,pending.get(20,TimeUnit.SECONDS));
        assertEquals(0,data(u.send("GET",PATH,null,false)).get("version").asLong());
      }finally{pool.shutdownNow();}
    }
    @Test void exhaustedVersionCannotWrapInMysql()throws Exception{
      var u=account();data(u.send("PUT",PATH,save(0,"NONE",List.of()),true));db.update("UPDATE user_game_preferences SET version=? WHERE user_id=?",Long.MAX_VALUE,u.user);
      assertEquals(409,u.send("PUT",PATH,save(Long.MAX_VALUE,"UNKNOWN",List.of()),true).statusCode());
      assertEquals(Long.MAX_VALUE,data(u.send("GET",PATH,null,false)).get("version").asLong());
    }
    @Test void databaseUniquenessForeignKeysAndStateChecksAreActive()throws Exception{
      var a=admin();String game=enabled(a);var u=account();data(u.send("PUT",PATH,save(0,"SELECTED",List.of(game)),true));
      assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_game_choices(user_id,game_id) VALUES(?,?)",u.user,Long.parseLong(game)));
      assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_game_choices(user_id,game_id) VALUES(?,?)",u.user,Long.MAX_VALUE));
      assertThrows(DataAccessException.class,()->db.update("UPDATE user_game_preferences SET version=0 WHERE user_id=?",u.user));
      assertThrows(DataAccessException.class,()->db.update("UPDATE user_game_preferences SET mode='ANY' WHERE user_id=?",u.user));
      assertThrows(DataAccessException.class,()->db.update("DELETE FROM matching_games WHERE id=?",Long.parseLong(game)));
      assertEquals(1,data(u.send("GET",PATH,null,false)).get("version").asLong());
    }
    @Test void savingDoesNotChangeOtherPrivateDataOrAuthorizations()throws Exception{
      var a=admin();String game=enabled(a);var u=account();
      var profile=db.queryForMap("SELECT * FROM user_profiles WHERE user_id=?",u.user);
      var preference=db.queryForMap("SELECT * FROM user_match_preferences WHERE user_id=?",u.user);
      data(u.send("PUT",PATH,save(0,"SELECTED",List.of(game)),true));
      assertEquals(profile,db.queryForMap("SELECT * FROM user_profiles WHERE user_id=?",u.user));assertEquals(preference,db.queryForMap("SELECT * FROM user_match_preferences WHERE user_id=?",u.user));
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_matching_consents WHERE user_id=?",Integer.class,u.user));
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_preferences WHERE user_id=?",Integer.class,u.user));
    }
    @Test void openApiUsesDistinctPrivateGameSchemas()throws Exception{
      var client=new Client();
      var docs=client.http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());
      assertEquals(200,docs.statusCode());var schemas=json.readTree(docs.body()).get("components").get("schemas");
      assertTrue(schemas.has("PersonalGameUpdate"));assertTrue(schemas.has("PersonalGamePreference"));assertTrue(schemas.has("PersonalGameItem"));
      assertEquals(Set.of("expectedVersion","mode","gameIds"),fields(schemas.get("PersonalGameUpdate").get("properties")));
      assertEquals(Set.of("version","mode","games"),fields(schemas.get("PersonalGamePreference").get("properties")));
    }
}
