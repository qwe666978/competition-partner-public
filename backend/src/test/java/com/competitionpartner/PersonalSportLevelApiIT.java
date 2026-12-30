package com.competitionpartner;

import com.competitionpartner.modules.user.dto.PersonalSportLevelDtos;
import com.competitionpartner.modules.user.mapper.PersonalSportLevelMapper;
import com.competitionpartner.modules.user.service.PersonalSportLevelService;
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
    "app.personal-sport.writes-per-minute=1000","app.personal-sport.reads-per-minute=1000",
    "app.personal-sport-levels.writes-per-minute=1000","app.personal-sport-levels.reads-per-minute=1000"})
class PersonalSportLevelApiIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired PersonalSportLevelService service;
    @Autowired com.competitionpartner.modules.user.service.PersonalSportService sports;
    @Autowired com.competitionpartner.modules.matching.service.SportLevelScaleService catalog;
    @MockitoSpyBean PersonalSportLevelMapper mapper;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>(), parents=new ArrayList<>();
    static final String PASSWORD="Synthetic-private-level-password-42";

    @BeforeEach void isolated() {
        assertEquals(13316,db.queryForObject("SELECT @@port",Integer.class));
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));
        assertTrue(db.queryForObject("SELECT VERSION()",String.class).startsWith("8."));
    }
    @AfterEach void cleanup() {
        for(long user:users) {
            for(String table:List.of("user_sport_level_preferences",
                    "user_sport_choices","user_sport_preferences","user_sport_matching_consents"))
                db.update("DELETE FROM "+table+" WHERE user_id=?",user);
        }
        for(long sport:parents) {
            db.update("DELETE FROM matching_sport_level_scale_events WHERE sport_id=?",sport);
            db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id IN (SELECT id FROM matching_sport_level_scales WHERE sport_id=?)",sport);
            db.update("DELETE FROM matching_sport_level_scales WHERE sport_id=?",sport);

            db.update("DELETE FROM matching_sport_events WHERE sport_id=?",sport);
            db.update("DELETE FROM matching_sports WHERE id=?",sport);
        }
        for(long user:users) {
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
        var c=new Client(); c.token();String email="private-level-"+UUID.randomUUID()+"@example.invalid";
        var r=c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","合成私有水平用户","ageBand","ADULT"),true);
        assertEquals(201,r.statusCode(),r.body());c.user=data(r).get("id").asLong();users.add(c.user);
        for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);
        data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true));c.token();return c;
    }
    long sport() {
        String code="S_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        db.update("INSERT INTO matching_sports(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成项目非正式词典',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",code);
        long id=db.queryForObject("SELECT id FROM matching_sports WHERE code=?",Long.class,code);parents.add(id);return id;
    }
    long scale(long sport,boolean enabled,int count) {
        String code="SCALE_"+UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        db.update("INSERT INTO matching_sport_level_scales(sport_id,code,name,level_count,enabled,version,created_at,updated_at) VALUES(?,?,'合成量表非正式',?,?,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",sport,code,count,enabled);
        long id=db.queryForObject("SELECT id FROM matching_sport_level_scales WHERE sport_id=? AND code=?",Long.class,sport,code);
        for(int i=0;i<count;i++)db.update("INSERT INTO matching_sport_scale_levels VALUES(?,?,?,?)",id,i,"LEVEL_"+i,"合成等级"+i);
        return id;
    }
    String path(long sport) { return "/me/sport-level-preferences/"+sport; }
    Map<String,Object> selected(long version,long scale,int index) { return Map.of("expectedVersion",version,"mode","SELECTED","scaleId",Long.toString(scale),"levelIndex",index,"confirmed",true); }
    Map<String,Object> unknown(long version) { return Map.of("expectedVersion",version,"mode","UNKNOWN","confirmed",true); }
    void choose(Client c,long version,long... ids)throws Exception {
        data(c.send("PUT","/me/sport-preference",Map.of("expectedVersion",version,"mode",ids.length==0?"NONE":"SELECTED","sportIds",Arrays.stream(ids).mapToObj(Long::toString).toList()),true));
    }
    JsonNode data(HttpResponse<String> r) { assertTrue(r.statusCode()==200 || r.statusCode()==201,r.body());return json.readTree(r.body()).get("data"); }
    Set<String> fields(JsonNode n) { var names=new HashSet<String>();n.properties().forEach(e->names.add(e.getKey()));return names; }

    @Test void missingIsNotLowestLevelAndSavingGrantsNoOtherPurpose()throws Exception {
        var c=account();long s=sport(),scale=scale(s,true,2);choose(c,0,s);
        var initial=data(c.send("GET",path(s),null,false));
        assertEquals(0,initial.get("version").asLong());assertEquals("UNKNOWN",initial.get("mode").asText());assertTrue(initial.get("selection").isNull());
        assertEquals(Set.of("version","mode","sport","sportSelected","selection"),fields(initial));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_level_preferences WHERE user_id=?",Integer.class,c.user));
        var saved=data(c.send("PUT",path(s),selected(0,scale,0),true));
        assertEquals("SELECTED",saved.get("mode").asText());assertEquals(0,saved.get("selection").get("level").get("index").asInt());
        assertEquals(Long.toString(scale),saved.get("selection").get("scaleId").asText());
        assertTrue(data(c.send("PUT",path(s),unknown(1),true)).get("selection").isNull());
        for(String table:List.of("user_sport_matching_consents","user_sport_position_matching_consents","user_sport_position_preferences"))
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE user_id=?",Integer.class,c.user));
    }

    @Test void onlyOwnerCanReadValuesEvenWhenAnotherAccountIsAdmin()throws Exception {
        var owner=account();long s=sport(),scale=scale(s,true,2);choose(owner,0,s);data(owner.send("PUT",path(s),selected(0,scale,1),true));
        var guest=new Client();assertEquals(401,guest.send("GET",path(s),null,false).statusCode());
        assertEquals(403,owner.send("PUT",path(s),unknown(1),false).statusCode());
        for(var other:List.of(account(),account("ADMIN"))) {
            assertEquals(404,other.send("GET",path(s),null,false).statusCode());
            assertEquals(400,other.send("GET",path(s)+"?userId="+owner.user,null,false).statusCode());
            assertEquals(404,other.send("GET",path(s)+"/available-scale",null,false).statusCode());
            choose(other,0,s);var own=data(other.send("GET",path(s),null,false));assertTrue(own.get("selection").isNull());
            assertEquals(0,own.get("version").asLong());
        }
        assertEquals(1,data(owner.send("GET",path(s),null,false)).get("selection").get("level").get("index").asInt());
    }

    @Test void availableScaleIsMinimalSelectedEnabledAndDoesNotSaveAnything()throws Exception {
        var c=account();long s=sport();choose(c,0,s);
        var empty=data(c.send("GET",path(s)+"/available-scale",null,false));assertTrue(empty.get("scale").isNull());
        long id=scale(s,true,20),disabled=scale(s,false,2);
        var available=data(c.send("GET",path(s)+"/available-scale",null,false));
        assertEquals(Set.of("sportId","scale"),fields(available));
        assertEquals(Set.of("id","code","name","levels"),fields(available.get("scale")));
        assertEquals(Long.toString(id),available.get("scale").get("id").asText());assertEquals(20,available.get("scale").get("levels").size());
        assertEquals(Set.of("index","code","name"),fields(available.get("scale").get("levels").get(0)));
        data(c.send("PUT",path(s),selected(0,id,19),true));
        assertEquals(409,c.send("PUT",path(s),selected(1,disabled,0),true).statusCode());
        db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s);
        assertEquals(404,c.send("GET",path(s)+"/available-scale",null,false).statusCode());
        assertEquals(id,data(c.send("GET",path(s),null,false)).get("selection").get("scaleId").asLong());
    }

    @Test void neverSelectedContextsCannotBeProbedOrCreatedByClearing()throws Exception {
        var c=account();long s=sport();db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s);
        for(long id:List.of(s,Long.MAX_VALUE)) {
            var read=c.send("GET",path(id),null,false);assertEquals(404,read.statusCode());
            assertEquals("SPORT_LEVEL_NOT_FOUND",json.readTree(read.body()).get("code").asText());
            assertEquals(404,c.send("GET",path(id)+"/available-scale",null,false).statusCode());
            assertEquals(404,c.send("PUT",path(id),unknown(0),true).statusCode());
        }
    }

    @Test void strictJsonQueryIdentityAndIndexTypesHaveNoSideEffects()throws Exception {
        var c=account();long s=sport(),scale=scale(s,true,2);choose(c,0,s);
        var bad=new ArrayList<Object>();
        for(var change:List.of(Map.of("expectedVersion","0"),Map.of("expectedVersion",0.5),Map.of("mode",true),
                Map.of("scaleId",scale),Map.of("levelIndex","0"),Map.of("levelIndex",0.5),Map.of("levelIndex",20),
                Map.of("confirmed","true"),Map.of("confirmed",false),Map.of("userId",c.user),Map.of("role","ADMIN"),Map.of("useForMatching",true))) {
            var input=new HashMap<>(selected(0,scale,0));input.putAll(change);bad.add(input);
        }
        for(String id:List.of("0","01","-1","9223372036854775808")) {
            var input=new HashMap<>(selected(0,scale,0));input.put("scaleId",id);bad.add(input);
        }
        var mixed=new HashMap<>(unknown(0));mixed.put("levelIndex",0);bad.add(mixed);
        var missing=new HashMap<>(selected(0,scale,0));missing.remove("confirmed");bad.add(missing);
        for(Object input:bad)assertEquals(400,c.send("PUT",path(s),input,true).statusCode());
        for(String suffix:List.of("?page=1","?userId="+c.user))assertEquals(400,c.send("GET",path(s)+suffix,null,false).statusCode());
        assertEquals(400,c.send("GET",path(s)+"/available-scale?userId="+c.user,null,false).statusCode());
        assertEquals(400,c.send("PUT",path(s)+"?actor=1",unknown(0),true).statusCode());
        for(String id:List.of("0","-1","01","9223372036854775808","abc"))assertEquals(400,c.send("GET","/me/sport-level-preferences/"+id,null,false).statusCode());
        for(String q:List.of("page=0","page=1&page=2","userId=1","size=100"))assertEquals(400,c.send("GET","/me/sport-level-preferences?"+q,null,false).statusCode());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_level_preferences WHERE user_id=?",Integer.class,c.user));
    }

    @Test void wrongSportScaleMissingIndexAndIncompleteDefinitionAreRejected()throws Exception {
        var c=account();long s=sport(),other=sport(),id=scale(s,true,2),wrong=scale(other,true,2);choose(c,0,s,other);
        assertEquals(409,c.send("PUT",path(s),selected(0,wrong,0),true).statusCode());
        assertEquals(409,c.send("PUT",path(s),selected(0,id,19),true).statusCode());
        db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id=? AND level_index=1",id);
        assertEquals(409,c.send("PUT",path(s),selected(0,id,0),true).statusCode());
        assertEquals(409,c.send("GET",path(s)+"/available-scale",null,false).statusCode());
        assertEquals(0,data(c.send("GET",path(s),null,false)).get("version").asLong());
    }

    @Test void disabledScaleAndParentRetainValueButCanAlwaysBeCleared()throws Exception {
        var c=account();long s=sport(),id=scale(s,true,2);choose(c,0,s);data(c.send("PUT",path(s),selected(0,id,1),true));
        db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",id);
        var retained=data(c.send("GET",path(s),null,false));assertFalse(retained.get("selection").get("scaleEnabled").asBoolean());
        assertEquals(409,c.send("PUT",path(s),selected(1,id,1),true).statusCode());
        db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s);
        assertFalse(data(c.send("GET",path(s),null,false)).get("sport").get("enabled").asBoolean());
        assertEquals("UNKNOWN",data(c.send("PUT",path(s),unknown(1),true)).get("mode").asText());
    }

    @Test void removingSportPreservesPrivateValueAndReselectingDoesNotGrantOrConvert()throws Exception {
        var c=account();long s=sport(),id=scale(s,true,2);choose(c,0,s);data(c.send("PUT",path(s),selected(0,id,1),true));choose(c,1);
        var old=data(c.send("GET",path(s),null,false));assertFalse(old.get("sportSelected").asBoolean());
        assertEquals(id,old.get("selection").get("scaleId").asLong());assertEquals(409,c.send("PUT",path(s),selected(1,id,0),true).statusCode());
        assertEquals(404,c.send("GET",path(s)+"/available-scale",null,false).statusCode());
        choose(c,2,s);assertEquals(1,data(c.send("GET",path(s),null,false)).get("version").asLong());
        choose(c,3);assertTrue(data(c.send("PUT",path(s),unknown(1),true)).get("selection").isNull());
    }

    @Test void newActiveScaleNeverMigratesOldPrivateSelection()throws Exception {
        var c=account();var admin=account("ADMIN");long s=sport(),old=scale(s,true,2),next=scale(s,false,3);choose(c,0,s);
        data(c.send("PUT",path(s),selected(0,old,1),true));
        catalog.state(admin.user,s,old,new com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.StateUpdate(1L,false,"合成停用旧版"));
        catalog.state(admin.user,s,next,new com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.StateUpdate(1L,true,"合成启用新版"));
        var retained=data(c.send("GET",path(s),null,false));assertEquals(old,retained.get("selection").get("scaleId").asLong());
        assertEquals(1,retained.get("version").asLong());assertFalse(retained.get("selection").get("scaleEnabled").asBoolean());
        assertEquals(next,data(c.send("GET",path(s)+"/available-scale",null,false)).get("scale").get("id").asLong());
        var noConfirm=new HashMap<>(selected(1,next,2));noConfirm.put("confirmed",false);
        assertEquals(400,c.send("PUT",path(s),noConfirm,true).statusCode());
        assertEquals(next,data(c.send("PUT",path(s),selected(1,next,2),true)).get("selection").get("scaleId").asLong());
    }

    @Test void projectVersionsAndRepeatedRequestsCannotOverwrite()throws Exception {
        var c=account();long a=sport(),b=sport(),x=scale(a,true,2),y=scale(b,true,2);choose(c,0,a,b);
        data(c.send("PUT",path(a),selected(0,x,0),true));data(c.send("PUT",path(b),selected(0,y,1),true));
        assertEquals(409,c.send("PUT",path(a),selected(0,x,0),true).statusCode());
        data(c.send("PUT",path(a),unknown(1),true));assertEquals(1,data(c.send("GET",path(b),null,false)).get("version").asLong());
        db.update("UPDATE user_sport_level_preferences SET version=? WHERE user_id=? AND sport_id=?",Long.MAX_VALUE,c.user,b);
        assertEquals(409,c.send("PUT",path(b),unknown(Long.MAX_VALUE),true).statusCode());
    }

    @Test void concurrentInitialSavesHaveExactlyOneWinner()throws Exception {
        var c=account();long s=sport(),id=scale(s,true,2);choose(c,0,s);var go=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var x=pool.submit(()->{go.await();return c.send("PUT",path(s),selected(0,id,0),true).statusCode();});
            var y=pool.submit(()->{go.await();return c.send("PUT",path(s),unknown(0),true).statusCode();});go.countDown();
            var codes=new ArrayList<>(List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);
        }finally{pool.shutdownNow();}
        assertEquals(1,db.queryForObject("SELECT version FROM user_sport_level_preferences WHERE user_id=? AND sport_id=?",Integer.class,c.user,s));
    }

    @Test void realForeignKeyFailureRollsBackAlreadyWrittenVersionAndLevel()throws Exception {
        var c=account();long s=sport(),id=scale(s,true,2);choose(c,0,s);data(c.send("PUT",path(s),selected(0,id,0),true));
        doAnswer(call->{
            db.update("UPDATE user_sport_level_preferences SET version=version+1,level_index=1 WHERE user_id=? AND sport_id=?",c.user,s);
            return db.update("UPDATE user_sport_level_preferences SET scale_id=? WHERE user_id=? AND sport_id=?",Long.MAX_VALUE,c.user,s);
        }).when(mapper).update(eq(c.user),eq(s),eq(1L),eq(PersonalSportLevelDtos.Mode.SELECTED),eq(id),eq(1),any());
        assertThrows(DataAccessException.class,()->service.save(c.user,s,new PersonalSportLevelDtos.Update(1L,PersonalSportLevelDtos.Mode.SELECTED,Long.toString(id),1,true)));
        var read=data(c.send("GET",path(s),null,false));assertEquals(1,read.get("version").asLong());assertEquals(0,read.get("selection").get("level").get("index").asInt());
    }

    @Test void compositeForeignKeysChecksAndUniqueUserSportProtectStoredValues()throws Exception {
        var c=account();long s=sport(),other=sport(),id=scale(s,true,2),wrong=scale(other,true,2);choose(c,0,s);data(c.send("PUT",path(s),selected(0,id,0),true));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_sport_level_preferences SET scale_id=? WHERE user_id=?",wrong,c.user));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_sport_level_preferences SET level_index=19 WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_sport_level_preferences SET mode='UNKNOWN' WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_sport_level_preferences SET scale_id=NULL WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_sport_level_preferences SET version=0 WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_sport_level_preferences VALUES(?,?,1,'UNKNOWN',NULL,NULL,UTC_TIMESTAMP(6))",c.user,s));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id=? AND level_index=0",id));
    }

    @Test void saveHoldsCatalogLocksUntilCommitBeforeScaleDisable()throws Exception {
        var c=account();var admin=account("ADMIN");long s=sport(),id=scale(s,true,2);choose(c,0,s);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        // Pause after a real shared selection lock; keep the actual MyBatis INSERT/cache flush.
        doAnswer(call->{
            var selection=db.queryForObject("SELECT id,enabled,level_count FROM matching_sport_level_scales WHERE sport_id=? AND id=? FOR SHARE",
                    (rs,i)->new PersonalSportLevelMapper.Selection(rs.getLong(1),rs.getBoolean(2),rs.getInt(3)),s,id);
            entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return selection;
        }).when(mapper).selectionLock(s,id);
        try {
            var saved=pool.submit(()->service.save(c.user,s,new PersonalSportLevelDtos.Update(0L,PersonalSportLevelDtos.Mode.SELECTED,Long.toString(id),0,true)));
            assertTrue(entered.await(10,TimeUnit.SECONDS));var started=new CountDownLatch(1);
            var disabled=pool.submit(()->{started.countDown();return catalog.state(admin.user,s,id,new com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.StateUpdate(1L,false,"合成并发停用"));});
            assertTrue(started.await(10,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->disabled.get(250,TimeUnit.MILLISECONDS));release.countDown();
            assertEquals(1,saved.get(10,TimeUnit.SECONDS).version());assertFalse(disabled.get(10,TimeUnit.SECONDS).enabled());
            assertFalse(data(c.send("GET",path(s),null,false)).get("selection").get("scaleEnabled").asBoolean());
        }finally{release.countDown();pool.shutdownNow();}
    }

    @Test void removingSportWaitsForPrivateSaveAndRetainsLevel()throws Exception {
        var c=account();long s=sport(),id=scale(s,true,2);choose(c,0,s);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        // Pause after a real shared selection lock; keep the actual MyBatis INSERT/cache flush.
        doAnswer(call->{
            var selection=db.queryForObject("SELECT id,enabled,level_count FROM matching_sport_level_scales WHERE sport_id=? AND id=? FOR SHARE",
                    (rs,i)->new PersonalSportLevelMapper.Selection(rs.getLong(1),rs.getBoolean(2),rs.getInt(3)),s,id);
            entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return selection;
        }).when(mapper).selectionLock(s,id);
        try {
            var saved=pool.submit(()->service.save(c.user,s,new PersonalSportLevelDtos.Update(0L,PersonalSportLevelDtos.Mode.SELECTED,Long.toString(id),0,true)));
            assertTrue(entered.await(10,TimeUnit.SECONDS));var started=new CountDownLatch(1);
            var removed=pool.submit(()->{started.countDown();return sports.save(c.user,new com.competitionpartner.modules.user.dto.PersonalSportDtos.Update(1L,com.competitionpartner.modules.user.dto.PersonalSportDtos.Mode.NONE,List.of()));});
            assertTrue(started.await(10,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->removed.get(250,TimeUnit.MILLISECONDS));release.countDown();saved.get(10,TimeUnit.SECONDS);removed.get(10,TimeUnit.SECONDS);
            var read=data(c.send("GET",path(s),null,false));assertFalse(read.get("sportSelected").asBoolean());assertEquals(id,read.get("selection").get("scaleId").asLong());
        }finally{release.countDown();pool.shutdownNow();}
    }

    @Test void listsOnlyOwnSelectedAndRetainedContextsWithDeduplicatedPagination()throws Exception {
        var c=account();var other=account();var ids=new ArrayList<Long>();
        for(int i=0;i<21;i++){long s=sport();ids.add(s);db.update("INSERT INTO user_sport_level_preferences VALUES(?,?,1,'UNKNOWN',NULL,NULL,UTC_TIMESTAMP(6))",c.user,s);}
        choose(c,0,ids.get(0));
        var one=data(c.send("GET","/me/sport-level-preferences",null,false));var two=data(c.send("GET","/me/sport-level-preferences?page=2",null,false));
        assertEquals(21,one.get("total").asInt());assertEquals(20,one.get("items").size());assertEquals(1,two.get("items").size());
        assertEquals(ids.get(20).longValue(),two.get("items").get(0).get("sport").get("id").asLong());
        assertEquals(0,data(other.send("GET","/me/sport-level-preferences",null,false)).get("total").asInt());
    }

    @Test void oneReadKeepsRepeatableSnapshotAndNextReadObservesDisable()throws Exception {
        var c=account();var admin=account("ADMIN");long s=sport(),id=scale(s,true,2);choose(c,0,s);data(c.send("PUT",path(s),selected(0,id,0),true));
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(call->{
            var row=db.queryForObject("SELECT version,mode,scale_id,level_index FROM user_sport_level_preferences WHERE user_id=? AND sport_id=?",
                    (rs,i)->new PersonalSportLevelMapper.Row(rs.getLong(1),PersonalSportLevelDtos.Mode.valueOf(rs.getString(2)),rs.getLong(3),rs.getInt(4)),c.user,s);
            entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return row;
        }).when(mapper).find(c.user,s);
        try {
            var read=pool.submit(()->service.read(c.user,s));assertTrue(entered.await(10,TimeUnit.SECONDS));
            catalog.state(admin.user,s,id,new com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.StateUpdate(1L,false,"合成快照核对"));
            release.countDown();assertTrue(read.get(10,TimeUnit.SECONDS).selection().scaleEnabled());
            assertFalse(service.read(c.user,s).selection().scaleEnabled());
        }finally{release.countDown();pool.shutdownNow();}
    }

    @Test void disabledAccountCannotReadAvailableOrWriteItsPrivateLevel()throws Exception {
        var c=account();long s=sport(),id=scale(s,true,2);choose(c,0,s);data(c.send("PUT",path(s),selected(0,id,0),true));
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);
        assertEquals(401,c.send("GET",path(s),null,false).statusCode());assertEquals(401,c.send("GET",path(s)+"/available-scale",null,false).statusCode());
        assertEquals(401,c.send("PUT",path(s),unknown(1),true).statusCode());
        assertEquals(1,db.queryForObject("SELECT version FROM user_sport_level_preferences WHERE user_id=? AND sport_id=?",Integer.class,c.user,s));
    }

    @Test void openApiSeparatesSelfReportedValueAndMinimalAvailableScale()throws Exception {
        var r=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,r.statusCode());var spec=json.readTree(r.body());var paths=spec.get("paths");
        assertTrue(paths.get("/api/v1/me/sport-level-preferences/{sport}/available-scale").has("get"));
        assertTrue(paths.get("/api/v1/me/sport-level-preferences/{sport}").has("put"));
        var schemas=spec.get("components").get("schemas");
        assertEquals(Set.of("id","code","name","levels"),fields(schemas.get("PersonalSportLevelAvailableScale").get("properties")));
        var choice=schemas.get("PersonalSportLevelChoice").get("properties");assertEquals("string",choice.get("scaleId").get("type").asText());
        assertFalse(choice.has("score"));assertFalse(choice.has("useForMatching"));assertFalse(choice.has("actorId"));
    }
}
