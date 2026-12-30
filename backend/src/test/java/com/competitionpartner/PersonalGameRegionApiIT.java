package com.competitionpartner;

import com.competitionpartner.modules.user.dto.PersonalGameRegionDtos;
import com.competitionpartner.modules.user.mapper.PersonalGameRegionMapper;
import com.competitionpartner.modules.user.service.PersonalGameRegionService;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real MySQL/HTTP/session/CSRF. All fixtures are explicitly synthetic. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.personal-game.writes-per-minute=1000","app.personal-game.reads-per-minute=1000",
    "app.personal-game-platforms.writes-per-minute=1000","app.personal-game-platforms.reads-per-minute=1000","app.personal-game-regions.writes-per-minute=1000","app.personal-game-regions.reads-per-minute=1000"})
class PersonalGameRegionApiIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired PersonalGameRegionService service;
    @Autowired com.competitionpartner.modules.user.service.PersonalGameService games;
    @Autowired com.competitionpartner.modules.matching.service.GamePlatformService catalog;
    @MockitoSpyBean PersonalGameRegionMapper mapper;
    @MockitoSpyBean com.competitionpartner.modules.matching.mapper.GamePlatformMapper platformRows;
    @Autowired org.mybatis.spring.SqlSessionTemplate sessions;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>(), parents=new ArrayList<>();
    static final String PASSWORD="Synthetic-private-platform-password-42";

    @BeforeEach void isolated() {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));
        assertTrue(db.queryForObject("SELECT VERSION()",String.class).startsWith("8."));
    }
    @AfterEach void cleanup() {
        for(long user:users) {
            for(String table:List.of("user_game_region_choices","user_game_region_preferences","user_game_platform_choices","user_game_platform_preferences",
                    "user_game_choices","user_game_preferences","user_game_matching_consents"))
                db.update("DELETE FROM "+table+" WHERE user_id=?",user);
        }
        for(long game:parents) {
            db.update("DELETE FROM matching_game_regions WHERE platform_id IN (SELECT id FROM matching_game_platforms WHERE game_id=?)",game);
            db.update("DELETE FROM matching_game_platform_events WHERE game_id=?",game);
            db.update("DELETE FROM matching_game_platforms WHERE game_id=?",game);
            db.update("DELETE FROM matching_game_events WHERE game_id=?",game);
            db.update("DELETE FROM matching_games WHERE id=?",game);
        }
        for(long user:users) {
            db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);
            db.update("DELETE FROM user_roles WHERE user_id=?",user);
            db.update("DELETE FROM user_profiles WHERE user_id=?",user);
            db.update("DELETE FROM users WHERE id=?",user);
        }
    }
    final class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        String csrf; long user;
        HttpResponse<String> send(String method,String path,Object body,boolean token)throws Exception {
            var r=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(20));
            if(token && csrf!=null)r.header("X-CSRF-TOKEN",csrf);
            if(body!=null)r.header("Content-Type","application/json");
            return http.send(r.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        void token()throws Exception { csrf=data(send("GET","/auth/csrf",null,false)).get("token").asText(); }
    }
    Client account(String... roles)throws Exception {
        var c=new Client(); c.token();String email="private-platform-"+UUID.randomUUID()+"@example.invalid";
        var r=c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","合成平台意愿用户","ageBand","ADULT"),true);
        assertEquals(201,r.statusCode(),r.body());c.user=data(r).get("id").asLong();users.add(c.user);
        for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);
        data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true));c.token();return c;
    }
    long game() {
        String code="S_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        db.update("INSERT INTO matching_games(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成游戏非正式词典',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",code);
        long id=db.queryForObject("SELECT id FROM matching_games WHERE code=?",Long.class,code);parents.add(id);return id;
    }
    long platform(long game,boolean enabled) {
        String code="P_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        db.update("INSERT INTO matching_game_platforms(game_id,code,name,enabled,version,created_at,updated_at) VALUES(?,?,'合成平台非正式词典',?,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",game,code,enabled);
        return db.queryForObject("SELECT id FROM matching_game_platforms WHERE game_id=? AND code=?",Long.class,game,code);
    }
    String path(long game) { return "/me/game-region-preferences/"+game; }
    Map<String,Object> input(long version,String mode,List<String> ids) { return Map.of("expectedVersion",version,"mode",mode,"regionIds",ids); }
    Map<String,Object> selected(long version,long... ids) { return input(version,"SELECTED",Arrays.stream(ids).mapToObj(Long::toString).toList()); }
    void choose(Client c,long version,long... ids)throws Exception {
        data(c.send("PUT","/me/game-preference",Map.of("expectedVersion",version,"mode",ids.length==0?"NONE":"SELECTED","gameIds",Arrays.stream(ids).mapToObj(Long::toString).toList()),true));
    }
    JsonNode data(HttpResponse<String> r) { assertTrue(r.statusCode()==200 || r.statusCode()==201,r.body());return json.readTree(r.body()).get("data"); }
    Set<String> fields(JsonNode n) { var names=new HashSet<String>();n.properties().forEach(e->names.add(e.getKey()));return names; }


    long region(long platform){String code="R_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);db.update("INSERT INTO matching_game_regions(platform_id,code,name,enabled,version,created_at,updated_at) VALUES(?,?,'合成区服',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",platform,code);return db.queryForObject("SELECT id FROM matching_game_regions WHERE platform_id=? AND code=?",Long.class,platform,code);}
    long context(Client c)throws Exception{long g=game(),p=platform(g,true);choose(c,0,g);data(c.send("PUT","/me/game-platform-preferences/"+g,Map.of("expectedVersion",0,"mode","SELECTED","platformIds",List.of(Long.toString(p))),true));return p;}
    @Test void databaseRejectsCrossPlatformChoice()throws Exception{
        var c=account();long p=context(c),other=region(platform(game(),true));data(c.send("PUT",path(p),input(0,"NONE",List.of()),true));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_game_region_choices(user_id,platform_id,region_id) VALUES(?,?,?)",c.user,p,other));assertEquals(0,mapper.choices(c.user,p).size());
    }
    @Test void regionDisableLockMakesSaveWaitThenReject()throws Exception{
        var c=account();long p=context(c),r=region(p);var attempted=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(i->{attempted.countDown();return sessions.getMapper(PersonalGameRegionMapper.class).selectionLock(p,r);}).when(mapper).selectionLock(p,r);
        try(var held=db.getDataSource().getConnection()){
            held.setAutoCommit(false);
            try{try(var q=held.prepareStatement("UPDATE matching_game_regions SET enabled=FALSE WHERE id=?")){q.setLong(1,r);q.executeUpdate();}
                var pending=pool.submit(()->service.save(c.user,p,new PersonalGameRegionDtos.Update(0L,PersonalGameRegionDtos.Mode.SELECTED,List.of(Long.toString(r)))));
                assertTrue(attempted.await(10,TimeUnit.SECONDS));assertFalse(pending.isDone());held.commit();
                var error=assertThrows(ExecutionException.class,()->pending.get(20,TimeUnit.SECONDS));assertInstanceOf(com.competitionpartner.common.ApiException.class,error.getCause());assertNull(mapper.find(c.user,p));
            }finally{held.rollback();}
        }finally{pool.shutdownNow();}
    }
    @Test void threeModesAndNoImplicitGrants()throws Exception{
        var c=account();long p=context(c),r=region(p);var initial=data(c.send("GET",path(p),null,false));assertEquals(0,initial.get("version").asLong());assertEquals("UNKNOWN",initial.get("mode").asText());assertEquals(Set.of("version","mode","platform","platformSelected","regions"),fields(initial));
        data(c.send("PUT",path(p),input(0,"NONE",List.of()),true));var saved=data(c.send("PUT",path(p),selected(1,r),true));assertEquals(2,saved.get("version").asLong());assertEquals(Long.toString(r),saved.get("regions").get(0).get("id").asText());
        data(c.send("PUT",path(p),input(2,"UNKNOWN",List.of()),true));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_platform_matching_consents WHERE user_id=?",Integer.class,c.user));
    }
    @Test void ownerOnlySessionCsrfAndStrictFields()throws Exception{
        var c=account();long p=context(c);assertEquals(401,new Client().send("GET",path(p),null,false).statusCode());assertEquals(404,account("ADMIN").send("GET",path(p),null,false).statusCode());
        assertEquals(403,c.send("PUT",path(p),input(0,"NONE",List.of()),false).statusCode());assertEquals(400,c.send("GET",path(p)+"?userId="+c.user,null,false).statusCode());
        var body=new HashMap<>(input(0,"NONE",List.of()));body.put("actorId",c.user);assertEquals(400,c.send("PUT",path(p),body,true).statusCode());
        body.remove("actorId");body.put("expectedVersion","0");assertEquals(400,c.send("PUT",path(p),body,true).statusCode());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_region_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void missingContextCannotBeCreatedByArbitraryRoute()throws Exception{
        var c=account();long p=platform(game(),true);assertEquals(404,c.send("GET",path(p),null,false).statusCode());assertEquals(404,c.send("PUT",path(p),input(0,"NONE",List.of()),true).statusCode());
    }
    @Test void wrongParentDuplicateAndBoundsRejectWithoutRows()throws Exception{
        var c=account();long p=context(c),r=region(p),other=region(platform(game(),true));
        assertEquals(409,c.send("PUT",path(p),selected(0,other),true).statusCode());assertEquals(400,c.send("PUT",path(p),selected(0,r,r),true).statusCode());assertEquals(400,c.send("PUT",path(p),selected(0),true).statusCode());assertEquals(400,c.send("PUT",path(p),selected(0,r,r+1,r+2,r+3,r+4,r+5),true).statusCode());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_region_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void disableAndParentRemovalPreserveHistoryButAllowClear()throws Exception{
        var c=account();long p=context(c),r=region(p);data(c.send("PUT",path(p),selected(0,r),true));db.update("UPDATE matching_game_regions SET enabled=FALSE WHERE id=?",r);
        assertFalse(data(c.send("GET",path(p),null,false)).get("regions").get(0).get("enabled").asBoolean());assertEquals(409,c.send("PUT",path(p),selected(1,r),true).statusCode());
        long game=db.queryForObject("SELECT game_id FROM matching_game_platforms WHERE id=?",Long.class,p);data(c.send("PUT","/me/game-preference",Map.of("expectedVersion",1,"mode","NONE","gameIds",List.of()),true));
        assertFalse(data(c.send("GET",path(p),null,false)).get("platformSelected").asBoolean());assertEquals(409,c.send("PUT",path(p),input(1,"NONE",List.of()),true).statusCode());data(c.send("PUT",path(p),input(1,"UNKNOWN",List.of()),true));assertEquals(1,data(c.send("GET","/me/game-region-preferences",null,false)).get("total").asLong());
    }
    @Test void concurrentFirstSaveHasOneWinnerAndStaleCannotOverwrite()throws Exception{
        var c=account();long p=context(c);var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try{var futures=new ArrayList<Future<Integer>>();for(int i=0;i<2;i++)futures.add(pool.submit(()->{ready.countDown();go.await();return c.send("PUT",path(p),input(0,"NONE",List.of()),true).statusCode();}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var codes=new ArrayList<Integer>();for(var f:futures)codes.add(f.get(30,TimeUnit.SECONDS));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
        assertEquals(409,c.send("PUT",path(p),input(0,"UNKNOWN",List.of()),true).statusCode());
    }
    @Test void realTransactionRollsBackDeletedChoicesAfterInjectedFailure()throws Exception{
        var c=account();long p=context(c),r=region(p);data(c.send("PUT",path(p),selected(0,r),true));doThrow(new IllegalStateException("synthetic after clear")).when(mapper).add(c.user,p,r);
        assertThrows(IllegalStateException.class,()->service.save(c.user,p,new PersonalGameRegionDtos.Update(1L,PersonalGameRegionDtos.Mode.SELECTED,List.of(Long.toString(r)))));assertEquals(1,mapper.find(c.user,p).version());assertEquals(1,mapper.choices(c.user,p).size());
    }
}
