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

/** Real HTTP/cookies/CSRF/MySQL; all game labels and accounts are synthetic. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
 "app.game-catalog.reads-per-minute=1000","app.game-catalog.writes-per-minute=1000"})
class GameCatalogApiIT {
    static final String PASSWORD="Synthetic-game-catalog-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource datasource;
    @Autowired com.competitionpartner.modules.matching.service.GameCatalogService service;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.competitionpartner.modules.matching.mapper.GameCatalogMapper mapper;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    @BeforeEach void isolated()throws Exception{assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));try(Connection c=datasource.getConnection()){assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM matching_games",Integer.class));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM matching_game_events",Integer.class));}
    final List<Long> gameIds=new ArrayList<>();
    @AfterEach void cleanup(){for(long game:gameIds){db.update("DELETE FROM matching_game_events WHERE game_id=?",game);db.update("DELETE FROM matching_games WHERE id=?",game);}for(long user:users){db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}users.clear();}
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
        var c=new Client();c.token();c.email="game-catalog-"+UUID.randomUUID()+"@example.invalid";
        var registered=c.send("POST","/auth/register",Map.of("email",c.email,"password",PASSWORD,"nickname","合成游戏词典测试用户","ageBand","ADULT"),true);
        assertEquals(201,registered.statusCode(),registered.body());c.user=json.readTree(registered.body()).get("data").get("id").asLong();users.add(c.user);
        assertEquals(200,c.send("POST","/auth/login",Map.of("email",c.email,"password",PASSWORD),true).statusCode());c.token();return c;
    }

    Client admin()throws Exception{var c=account();db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",c.user);data(c.send("POST","/auth/login",Map.of("email",c.email,"password",PASSWORD),true));c.token();return c;}
    JsonNode data(HttpResponse<String> r){assertTrue(r.statusCode()==200 || r.statusCode()==201,r.body());return json.readTree(r.body()).get("data");}
    Map<String,Object> input(String code,String game){return Map.of("code",code,"name",game,"reason","合成词典测试，非正式游戏资料");}
    JsonNode create(Client admin,String code,String game)throws Exception{var r=data(admin.send("POST","/admin/matching-games",input(code,game),true));gameIds.add(r.get("id").asLong());return r;}
    JsonNode create(Client admin)throws Exception{return create(admin,"S_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT),"合成游戏");}
    Map<String,Object> state(long version,boolean enabled){return Map.of("expectedVersion",version,"enabled",enabled,"reason","合成启停操作，非人工核验完成");}
    String route(long id){return "/admin/matching-games/"+id+"/state";}
    JsonNode publicList(String keyword)throws Exception{return data(new Client().send("GET","/matching-games?keyword="+URLEncoder.encode(keyword,java.nio.charset.StandardCharsets.UTF_8),null,false));}

    Set<String> fields(JsonNode n){var names=new HashSet<String>();n.properties().forEach(e->names.add(e.getKey()));return names;}
    @Test void unicodeSearchWorksAgainstAsciiCodeAndKeepsLiteralMatching()throws Exception{
        var a=admin();var s=create(a,"UNICODE_"+UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT),"中文项目甲Ω_%");
        long id=s.get("id").asLong();data(a.send("PUT",route(id),state(1,true),true));
        for(String q:List.of("中文项目甲","Ω","_%")){
            var p=publicList(q);assertEquals(1,p.get("total").asInt());assertEquals(id,p.get("items").get(0).get("id").asLong());
            var adminPage=data(a.send("GET","/admin/matching-games?keyword="+URLEncoder.encode(q,java.nio.charset.StandardCharsets.UTF_8),null,false));
            assertEquals(1,adminPage.get("total").asInt());
        }
        assertEquals(0,publicList("缺失Ω漢字").get("total").asInt());
        assertEquals(0,publicList("unicode_").get("total").asInt());
    }
    @Test void lifecycleAndRenameKeepCodeAndAudit()throws Exception{
        var a=admin();var s=create(a);long id=s.get("id").asLong();String code=s.get("code").asText();
        assertFalse(s.get("enabled").asBoolean());assertEquals(0,publicList(code).get("total").asInt());
        data(a.send("PUT",route(id),state(1,true),true));
        var renamed=data(a.send("PUT","/admin/matching-games/"+id+"/name",Map.of("expectedVersion",2,"name","合成游戏新名称","reason","合成改名"),true));
        assertEquals(code,renamed.get("code").asText());assertEquals(3,renamed.get("version").asLong());
        assertEquals(Set.of("id","code","name"),fields(publicList(code).get("items").get(0)));
        data(a.send("PUT",route(id),state(3,false),true));assertEquals(0,publicList(code).get("total").asInt());
        assertEquals(409,a.send("POST","/admin/matching-games",input(code,"其他名称"),true).statusCode());
        assertEquals(List.of("CREATED","ENABLED","RENAMED","DISABLED"),db.queryForList("SELECT action FROM matching_game_events WHERE game_id=? ORDER BY version",String.class,id));
        assertEquals(List.of("合成游戏","合成游戏","合成游戏新名称","合成游戏新名称"),db.queryForList("SELECT name_snapshot FROM matching_game_events WHERE game_id=? ORDER BY version",String.class,id));
    }
    @Test void privilegesCsrfAndIdentityAreServerChecked()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();var guest=new Client();guest.token();assertEquals(401,guest.send("GET","/admin/matching-games",null,false).statusCode());
        var user=account();assertEquals(403,user.send("POST","/admin/matching-games",input("S_DENIED","合成"),true).statusCode());
        db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'MODERATOR')",user.user);data(user.send("POST","/auth/login",Map.of("email",user.email,"password",PASSWORD),true));user.token();assertEquals(403,user.send("PUT",route(id),state(1,true),true).statusCode());
        assertEquals(403,a.send("PUT",route(id),state(1,true),false).statusCode());
        var forged=new HashMap<String,Object>(input("S_FORGED","合成"));forged.put("actorId",a.user);assertEquals(400,a.send("POST","/admin/matching-games",forged,true).statusCode());
        assertEquals(404,a.send("DELETE","/admin/matching-games/"+id,null,true).statusCode());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_games WHERE id=?",Integer.class,id));
    }
    @Test void invalidCodesQueriesVersionsAndRenamesHaveNoWrites()throws Exception{
        var a=admin();for(String code:List.of("bad","有中文","S-1","X","S_"+"X".repeat(39))){assertEquals(400,a.send("POST","/admin/matching-games",input(code,"合成"),true).statusCode());}
        long id=create(a).get("id").asLong();for(Object version:List.of("1",1.1,0)){assertEquals(400,a.send("PUT",route(id),Map.of("expectedVersion",version,"enabled",true,"reason","合成"),true).statusCode());}
        assertEquals(400,a.send("PUT","/admin/matching-games/"+id+"/name",Map.of("expectedVersion",1,"name","x\u200by","reason","合成"),true).statusCode());
        assertEquals(400,a.send("PUT","/admin/matching-games/"+id+"/name",Map.of("expectedVersion",1,"name","合成","code","NEW_CODE","reason","合成"),true).statusCode());
        for(String q:List.of("page=0","size=51","page=1&page=2","role=ADMIN")){assertEquals(400,a.send("GET","/matching-games?"+q,null,false).statusCode());}
        assertEquals(1,db.queryForObject("SELECT version FROM matching_games WHERE id=?",Integer.class,id));
    }
    @Test void concurrentRenameAndStateHaveOneWinner()throws Exception{
        var a=admin();var b=admin();long id=create(a).get("id").asLong();var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
        try{var x=pool.submit(()->{go.await();return a.send("PUT",route(id),state(1,true),true).statusCode();});var y=pool.submit(()->{go.await();return b.send("PUT","/admin/matching-games/"+id+"/name",Map.of("expectedVersion",1,"name","合成并发","reason","合成"),true).statusCode();});go.countDown();var codes=new ArrayList<>(List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM matching_game_events WHERE game_id=?",Integer.class,id));
    }
    @Test void failedAuditRollsBackMutation()throws Exception{
        var a=admin();var s=create(a);long id=s.get("id").asLong();
        org.mockito.Mockito.doThrow(new IllegalStateException("synthetic audit failure")).when(mapper).event(org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any());
        assertThrows(IllegalStateException.class,()->service.rename(a.user,id,new com.competitionpartner.modules.matching.dto.GameCatalogDtos.NameUpdate(1L,"不会保存","合成回滚")));
        assertEquals(1,db.queryForObject("SELECT version FROM matching_games WHERE id=?",Integer.class,id));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_game_events WHERE game_id=?",Integer.class,id));assertEquals("合成游戏",db.queryForObject("SELECT name FROM matching_games WHERE id=?",String.class,id));
    }
    @Test void concurrentCodeCreationHasOneRecordAndOneCreationEvent()throws Exception{
        var a=admin();var b=admin();String code="G_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
        try{var x=pool.submit(()->{go.await();return a.send("POST","/admin/matching-games",input(code,"合成并发游戏"),true);});var y=pool.submit(()->{go.await();return b.send("POST","/admin/matching-games",input(code,"合成并发游戏"),true);});go.countDown();
            var first=x.get(30,TimeUnit.SECONDS);var second=y.get(30,TimeUnit.SECONDS);var statuses=new ArrayList<>(List.of(first.statusCode(),second.statusCode()));Collections.sort(statuses);assertEquals(List.of(201,409),statuses);
            long id=data(first.statusCode()==201?first:second).get("id").asLong();gameIds.add(id);
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_games WHERE code=?",Integer.class,code));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_game_events WHERE game_id=?",Integer.class,id));
        }finally{pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void failedAuditAlsoRollsBackCreateAndState()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();String code="G_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        org.mockito.Mockito.doThrow(new IllegalStateException("synthetic audit failure")).when(mapper).event(org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any());
        assertThrows(IllegalStateException.class,()->service.create(a.user,new com.competitionpartner.modules.matching.dto.GameCatalogDtos.Create(code,"回滚合成游戏","合成回滚")));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM matching_games WHERE code=?",Integer.class,code));
        assertThrows(IllegalStateException.class,()->service.state(a.user,id,new com.competitionpartner.modules.matching.dto.GameCatalogDtos.StateUpdate(1L,true,"合成回滚")));
        assertEquals(1,db.queryForObject("SELECT version FROM matching_games WHERE id=?",Integer.class,id));assertFalse(db.queryForObject("SELECT enabled FROM matching_games WHERE id=?",Boolean.class,id));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_game_events WHERE game_id=?",Integer.class,id));
    }
    @Test void revokedRoleAndDisabledAccountCannotKeepWriting()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();db.update("DELETE FROM user_roles WHERE user_id=? AND role='ADMIN'",a.user);
        assertEquals(401,a.send("PUT",route(id),state(1,true),true).statusCode());
        assertThrows(com.competitionpartner.common.ApiException.class,()->service.state(a.user,id,new com.competitionpartner.modules.matching.dto.GameCatalogDtos.StateUpdate(1L,true,"合成拒绝")));
        var b=admin();db.update("UPDATE users SET status='DISABLED' WHERE id=?",b.user);assertEquals(401,b.send("PUT",route(id),state(1,true),true).statusCode());
        assertEquals(1,db.queryForObject("SELECT version FROM matching_games WHERE id=?",Integer.class,id));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_game_events WHERE game_id=?",Integer.class,id));
    }
    @Test void strictBooleansAndDatabaseConstraintsRejectInvalidState()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();for(Object enabled:List.of("true",1,0)){assertEquals(400,a.send("PUT",route(id),Map.of("expectedVersion",1,"enabled",enabled,"reason","合成非法类型"),true).statusCode());}
        assertThrows(DataAccessException.class,()->db.update("UPDATE matching_games SET enabled=2 WHERE id=?",id));assertThrows(DataAccessException.class,()->db.update("UPDATE matching_games SET version=0 WHERE id=?",id));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO matching_game_events(game_id,version,actor_id,action,name_snapshot,reason,created_at) VALUES(?,2,?,'INVALID','合成','合成',CURRENT_TIMESTAMP(6))",id,a.user));
        assertEquals(1,db.queryForObject("SELECT version FROM matching_games WHERE id=?",Integer.class,id));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_game_events WHERE game_id=?",Integer.class,id));
    }
}
