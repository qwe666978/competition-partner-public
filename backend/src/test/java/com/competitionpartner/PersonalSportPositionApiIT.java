package com.competitionpartner;

import com.competitionpartner.modules.user.dto.PersonalSportPositionDtos;
import com.competitionpartner.modules.user.mapper.PersonalSportPositionMapper;
import com.competitionpartner.modules.user.service.PersonalSportPositionService;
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
    "app.personal-sport-positions.writes-per-minute=1000","app.personal-sport-positions.reads-per-minute=1000"})
class PersonalSportPositionApiIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired PersonalSportPositionService service;
    @Autowired com.competitionpartner.modules.user.service.PersonalSportService sports;
    @Autowired com.competitionpartner.modules.matching.service.SportPositionService catalog;
    @MockitoSpyBean PersonalSportPositionMapper mapper;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>(), parents=new ArrayList<>();
    static final String PASSWORD="Synthetic-private-position-password-42";

    @BeforeEach void isolated() {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));
        assertTrue(db.queryForObject("SELECT VERSION()",String.class).startsWith("8."));
    }
    @AfterEach void cleanup() {
        for(long user:users) {
            for(String table:List.of("user_sport_position_choices","user_sport_position_preferences",
                    "user_sport_choices","user_sport_preferences","user_sport_matching_consents"))
                db.update("DELETE FROM "+table+" WHERE user_id=?",user);
        }
        for(long sport:parents) {
            db.update("DELETE FROM matching_sport_position_events WHERE sport_id=?",sport);
            db.update("DELETE FROM matching_sport_positions WHERE sport_id=?",sport);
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
        var c=new Client(); c.token();String email="private-position-"+UUID.randomUUID()+"@example.invalid";
        var r=c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","合成位置意愿用户","ageBand","ADULT"),true);
        assertEquals(201,r.statusCode(),r.body());c.user=data(r).get("id").asLong();users.add(c.user);
        for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);
        data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true));c.token();return c;
    }
    long sport() {
        String code="S_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        db.update("INSERT INTO matching_sports(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成项目非正式词典',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",code);
        long id=db.queryForObject("SELECT id FROM matching_sports WHERE code=?",Long.class,code);parents.add(id);return id;
    }
    long position(long sport,boolean enabled) {
        String code="P_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        db.update("INSERT INTO matching_sport_positions(sport_id,code,name,enabled,version,created_at,updated_at) VALUES(?,?,'合成位置非正式词典',?,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",sport,code,enabled);
        return db.queryForObject("SELECT id FROM matching_sport_positions WHERE sport_id=? AND code=?",Long.class,sport,code);
    }
    String path(long sport) { return "/me/sport-position-preferences/"+sport; }
    Map<String,Object> input(long version,String mode,List<String> ids) { return Map.of("expectedVersion",version,"mode",mode,"positionIds",ids); }
    Map<String,Object> selected(long version,long... ids) { return input(version,"SELECTED",Arrays.stream(ids).mapToObj(Long::toString).toList()); }
    void choose(Client c,long version,long... ids)throws Exception {
        data(c.send("PUT","/me/sport-preference",Map.of("expectedVersion",version,"mode",ids.length==0?"NONE":"SELECTED","sportIds",Arrays.stream(ids).mapToObj(Long::toString).toList()),true));
    }
    JsonNode data(HttpResponse<String> r) { assertTrue(r.statusCode()==200 || r.statusCode()==201,r.body());return json.readTree(r.body()).get("data"); }
    Set<String> fields(JsonNode n) { var names=new HashSet<String>();n.properties().forEach(e->names.add(e.getKey()));return names; }

    @Test void defaultsAndThreeModesArePrivateAndDoNotGrantAnything()throws Exception {
        var c=account();long s=sport(),p=position(s,true);choose(c,0,s);
        var initial=data(c.send("GET",path(s),null,false));assertEquals(0,initial.get("version").asLong());assertEquals("UNKNOWN",initial.get("mode").asText());assertTrue(initial.get("sportSelected").asBoolean());assertEquals(0,initial.get("positions").size());
        assertEquals(Set.of("version","mode","sport","sportSelected","positions"),fields(initial));
        assertEquals("ANY",data(c.send("PUT",path(s),input(0,"ANY",List.of()),true)).get("mode").asText());
        var saved=data(c.send("PUT",path(s),selected(1,p),true));assertEquals(2,saved.get("version").asLong());assertEquals(Set.of("id","code","name","enabled"),fields(saved.get("positions").get(0)));
        assertEquals("UNKNOWN",data(c.send("PUT",path(s),input(2,"UNKNOWN",List.of()),true)).get("mode").asText());
        assertEquals(1,db.queryForObject("SELECT version FROM user_sport_preferences WHERE user_id=?",Integer.class,c.user));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_matching_consents WHERE user_id=?",Integer.class,c.user));
        assertFalse(data(c.send("GET","/me",null,false)).get("discoverable").asBoolean());
    }
    @Test void guestCsrfOtherUserAndAdminCannotReadAnOwnersChoice()throws Exception {
        var owner=account();long s=sport(),p=position(s,true);choose(owner,0,s);data(owner.send("PUT",path(s),selected(0,p),true));
        assertEquals(401,new Client().send("GET",path(s),null,false).statusCode());
        assertEquals(403,owner.send("PUT",path(s),input(1,"ANY",List.of()),false).statusCode());
        for(var other:List.of(account(),account("ADMIN"))) {
            assertEquals(404,other.send("GET",path(s),null,false).statusCode());
            assertEquals(400,other.send("GET",path(s)+"?userId="+owner.user,null,false).statusCode());
            choose(other,0,s);assertEquals("UNKNOWN",data(other.send("GET",path(s),null,false)).get("mode").asText());
            assertEquals(0,data(other.send("GET",path(s),null,false)).get("positions").size());
        }
        assertEquals(1,data(owner.send("GET",path(s),null,false)).get("positions").size());
    }
    @Test void unselectedNeverSavedProjectsHaveUniform404AndCannotBeProbed()throws Exception {
        var c=account();long s=sport();db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s);
        for(long id:List.of(s,Long.MAX_VALUE)) {
            assertEquals(404,c.send("GET",path(id),null,false).statusCode());
            assertEquals(404,c.send("PUT",path(id),input(0,"UNKNOWN",List.of()),true).statusCode());
        }
    }
    @Test void strictBodiesIdsAndQueriesRejectWithoutCreatingARecord()throws Exception {
        var c=account();long s=sport(),p=position(s,true);choose(c,0,s);
        var invalid=new ArrayList<Object>(List.of(input(0,"SELECTED",List.of()),input(0,"ANY",List.of(Long.toString(p))),input(0,"UNKNOWN",List.of("1")),selected(0,p,p),input(0,"SELECTED",Collections.nCopies(6,"1")),input(0,"SELECTED",List.of("01")),input(0,"SELECTED",List.of("9223372036854775808"))));
        invalid.add(Map.of("expectedVersion","0","mode","ANY","positionIds",List.of()));
        invalid.add(Map.of("expectedVersion",0.5,"mode","ANY","positionIds",List.of()));
        invalid.add(Map.of("expectedVersion",0,"mode","ANY","positionIds",List.of(),"userId",c.user));
        invalid.add(Map.of("expectedVersion",0,"mode",true,"positionIds",List.of()));
        invalid.add(Map.of("expectedVersion",0,"mode","SELECTED","positionIds",List.of(p)));
        for(Object value:invalid)assertEquals(400,c.send("PUT",path(s),value,true).statusCode());
        assertEquals(400,c.send("GET",path(s)+"?page=1",null,false).statusCode());
        assertEquals(400,c.send("PUT",path(s)+"?actor=1",input(0,"ANY",List.of()),true).statusCode());
        for(String id:List.of("0","-1","01","9223372036854775808","abc"))assertEquals(400,c.send("GET","/me/sport-position-preferences/"+id,null,false).statusCode());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_position_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void exactlyFiveAreSortedAndAnotherProjectsPositionIsRejected()throws Exception {
        var c=account();long s=sport(),other=sport();choose(c,0,s,other);var ids=new ArrayList<Long>();for(int i=0;i<5;i++)ids.add(position(s,true));var reverse=new ArrayList<>(ids);Collections.reverse(reverse);
        var saved=data(c.send("PUT",path(s),input(0,"SELECTED",reverse.stream().map(Object::toString).toList()),true));
        for(int i=0;i<5;i++)assertEquals(ids.get(i).longValue(),saved.get("positions").get(i).get("id").asLong());
        assertEquals(409,c.send("PUT",path(s),selected(1,position(other,true)),true).statusCode());
        assertEquals(1,data(c.send("GET",path(s),null,false)).get("version").asLong());
    }
    @Test void disabledProjectAndPositionRetainPrivateValuesAndCanBeCleared()throws Exception {
        var c=account();long s=sport(),p=position(s,true);choose(c,0,s);data(c.send("PUT",path(s),selected(0,p),true));
        db.update("UPDATE matching_sport_positions SET enabled=FALSE WHERE id=?",p);
        assertFalse(data(c.send("GET",path(s),null,false)).get("positions").get(0).get("enabled").asBoolean());
        assertEquals(409,c.send("PUT",path(s),selected(1,p),true).statusCode());
        db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s);
        var read=data(c.send("GET",path(s),null,false));assertFalse(read.get("sport").get("enabled").asBoolean());assertEquals(1,read.get("positions").size());
        assertEquals(409,c.send("PUT",path(s),input(1,"ANY",List.of()),true).statusCode());
        assertEquals("UNKNOWN",data(c.send("PUT",path(s),input(1,"UNKNOWN",List.of()),true)).get("mode").asText());
    }
    @Test void removingAndReselectingASportPreservesPositionsAndDoesNotGrantConsent()throws Exception {
        var c=account();long s=sport(),p=position(s,true);choose(c,0,s);data(c.send("PUT",path(s),selected(0,p),true));choose(c,1);
        var retained=data(c.send("GET",path(s),null,false));assertFalse(retained.get("sportSelected").asBoolean());assertEquals(1,retained.get("positions").size());
        assertEquals(409,c.send("PUT",path(s),input(1,"ANY",List.of()),true).statusCode());
        choose(c,2,s);var back=data(c.send("GET",path(s),null,false));assertTrue(back.get("sportSelected").asBoolean());assertEquals(1,back.get("version").asLong());assertEquals(p,back.get("positions").get(0).get("id").asLong());
        choose(c,3);data(c.send("PUT",path(s),input(1,"UNKNOWN",List.of()),true));assertEquals(0,data(c.send("GET",path(s),null,false)).get("positions").size());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_matching_consents WHERE user_id=?",Integer.class,c.user));
    }
    @Test void perProjectVersionsRetriesAndOverflowCannotOverwrite()throws Exception {
        var c=account();long a=sport(),b=sport();choose(c,0,a,b);
        data(c.send("PUT",path(a),input(0,"ANY",List.of()),true));data(c.send("PUT",path(b),input(0,"ANY",List.of()),true));
        assertEquals(409,c.send("PUT",path(a),input(0,"UNKNOWN",List.of()),true).statusCode());
        data(c.send("PUT",path(a),input(1,"UNKNOWN",List.of()),true));assertEquals(1,data(c.send("GET",path(b),null,false)).get("version").asLong());
        db.update("UPDATE user_sport_position_preferences SET version=? WHERE user_id=? AND sport_id=?",Long.MAX_VALUE,c.user,b);
        assertEquals(409,c.send("PUT",path(b),input(Long.MAX_VALUE,"UNKNOWN",List.of()),true).statusCode());
    }
    @Test void concurrentFirstSaveOnlyOneSucceeds()throws Exception {
        var c=account();long s=sport();choose(c,0,s);var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
        try {
            var x=pool.submit(()->{go.await();return c.send("PUT",path(s),input(0,"ANY",List.of()),true).statusCode();});
            var y=pool.submit(()->{go.await();return c.send("PUT",path(s),input(0,"UNKNOWN",List.of()),true).statusCode();});go.countDown();
            var codes=new ArrayList<>(List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);
        }finally{pool.shutdownNow();}
        assertEquals(1,db.queryForObject("SELECT version FROM user_sport_position_preferences WHERE user_id=? AND sport_id=?",Integer.class,c.user,s));
    }
    @Test void actualForeignKeyFailureRollsBackVersionClearAndSelection()throws Exception {
        var c=account();long s=sport(),old=position(s,true),next=position(s,true);choose(c,0,s);data(c.send("PUT",path(s),selected(0,old),true));
        doAnswer(i->{db.update("INSERT INTO user_sport_position_choices(user_id,sport_id,position_id) VALUES(?,?,?)",c.user,s,Long.MAX_VALUE);return null;}).when(mapper).add(c.user,s,next);
        assertThrows(DataAccessException.class,()->service.save(c.user,s,new PersonalSportPositionDtos.Update(1L,PersonalSportPositionDtos.Mode.SELECTED,List.of(Long.toString(next)))));
        var read=data(c.send("GET",path(s),null,false));assertEquals(1,read.get("version").asLong());assertEquals(old,read.get("positions").get(0).get("id").asLong());
    }
    @Test void databaseConstraintsPreventCrossProjectDuplicatesAndInvalidModes()throws Exception {
        var c=account();long s=sport(),other=sport(),p=position(s,true),wrong=position(other,true);choose(c,0,s);data(c.send("PUT",path(s),selected(0,p),true));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_sport_position_choices VALUES(?,?,?)",c.user,s,wrong));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_sport_position_choices VALUES(?,?,?)",c.user,s,p));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_sport_position_preferences SET mode='NONE' WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_sport_position_preferences SET version=0 WHERE user_id=?",c.user));
    }
    @Test void saveLocksSelectedPositionUntilCommitBeforeAdminDisablesIt()throws Exception {
        var c=account();var admin=account("ADMIN");long s=sport(),p=position(s,true);choose(c,0,s);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        doAnswer(i->{entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));db.update("DELETE FROM user_sport_position_choices WHERE user_id=? AND sport_id=?",c.user,s);return null;}).when(mapper).clear(c.user,s);
        try {
            var saved=pool.submit(()->service.save(c.user,s,new PersonalSportPositionDtos.Update(0L,PersonalSportPositionDtos.Mode.SELECTED,List.of(Long.toString(p)))));
            assertTrue(entered.await(10,TimeUnit.SECONDS));var started=new CountDownLatch(1);
            var disabled=pool.submit(()->{started.countDown();return catalog.state(admin.user,s,p,new com.competitionpartner.modules.matching.dto.SportPositionDtos.StateUpdate(1L,false,"合成并发停用"));});
            assertTrue(started.await(10,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->disabled.get(250,TimeUnit.MILLISECONDS));release.countDown();
            assertEquals(1,saved.get(10,TimeUnit.SECONDS).version());assertFalse(disabled.get(10,TimeUnit.SECONDS).enabled());
            assertFalse(data(c.send("GET",path(s),null,false)).get("positions").get(0).get("enabled").asBoolean());
        }finally{release.countDown();pool.shutdownNow();}
    }
    @Test void parentPreferenceRemovalWaitsForSaveAndDoesNotDeletePrivatePosition()throws Exception {
        var c=account();long s=sport(),p=position(s,true);choose(c,0,s);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        doAnswer(i->{entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));db.update("DELETE FROM user_sport_position_choices WHERE user_id=? AND sport_id=?",c.user,s);return null;}).when(mapper).clear(c.user,s);
        try {
            var saved=pool.submit(()->service.save(c.user,s,new PersonalSportPositionDtos.Update(0L,PersonalSportPositionDtos.Mode.SELECTED,List.of(Long.toString(p)))));
            assertTrue(entered.await(10,TimeUnit.SECONDS));var started=new CountDownLatch(1);
            var removed=pool.submit(()->{started.countDown();return sports.save(c.user,new com.competitionpartner.modules.user.dto.PersonalSportDtos.Update(1L,com.competitionpartner.modules.user.dto.PersonalSportDtos.Mode.NONE,List.of()));});
            assertTrue(started.await(10,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->removed.get(250,TimeUnit.MILLISECONDS));release.countDown();saved.get(10,TimeUnit.SECONDS);removed.get(10,TimeUnit.SECONDS);
            var read=data(c.send("GET",path(s),null,false));assertFalse(read.get("sportSelected").asBoolean());assertEquals(1,read.get("positions").size());
        }finally{release.countDown();pool.shutdownNow();}
    }
    @Test void disabledAccountCannotAccessOrChangeStoredPreference()throws Exception {
        var c=account();long s=sport();choose(c,0,s);data(c.send("PUT",path(s),input(0,"ANY",List.of()),true));
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);
        assertEquals(401,c.send("GET",path(s),null,false).statusCode());assertEquals(401,c.send("PUT",path(s),input(1,"UNKNOWN",List.of()),true).statusCode());
        assertEquals(1,db.queryForObject("SELECT version FROM user_sport_position_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void openApiUsesDistinctPrivateSchemas()throws Exception {
        var r=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());
        var spec=json.readTree(r.body());var schemas=spec.get("components").get("schemas");
        for(String name:List.of("PersonalSportPositionMode","PersonalSportPositionUpdate","PersonalSportPositionItem","PersonalSportPositionPreference","PersonalSportPositionPage"))assertNotNull(schemas.get(name),name);
        assertNotNull(spec.get("paths").get("/api/v1/me/sport-position-preferences/{sport}").get("put"));
        assertNotNull(spec.get("paths").get("/api/v1/me/sport-position-preferences").get("get"));
    }
    @Test void privateListFindsRemovedRecordsAndCurrentSelectionsWithoutDuplicates()throws Exception {
        var c=account();long a=sport(),b=sport(),p=position(a,true);choose(c,0,a,b);data(c.send("PUT",path(a),selected(0,p),true));choose(c,1,b);
        String list="/me/sport-position-preferences";var r=data(c.send("GET",list,null,false));assertEquals(2,r.get("total").asInt());assertEquals(2,r.get("items").size());
        assertEquals(a,r.get("items").get(0).get("sport").get("id").asLong());assertFalse(r.get("items").get(0).get("sportSelected").asBoolean());assertEquals(1,r.get("items").get(0).get("positions").size());
        assertEquals("UNKNOWN",r.get("items").get(1).get("mode").asText());
        var other=account("ADMIN");assertEquals(0,data(other.send("GET",list,null,false)).get("total").asInt());assertEquals(401,new Client().send("GET",list,null,false).statusCode());
        for(String q:List.of("?userId="+c.user,"?size=50","?page=0","?page=1&page=2"))assertEquals(400,c.send("GET",list+q,null,false).statusCode());
    }
    @Test void privateContextListHasStableTwentyItemPages()throws Exception {
        var c=account();var ids=new ArrayList<Long>();
        for(int i=0;i<21;i++) {long s=sport();ids.add(s);db.update("INSERT INTO user_sport_position_preferences(user_id,sport_id,version,mode,updated_at) VALUES(?,?,1,'ANY',UTC_TIMESTAMP(6))",c.user,s);}
        choose(c,0,ids.get(20));var first=data(c.send("GET","/me/sport-position-preferences",null,false));var second=data(c.send("GET","/me/sport-position-preferences?page=2",null,false));
        assertEquals(20,first.get("items").size());assertEquals(21,first.get("total").asInt());assertEquals(20,first.get("size").asInt());assertEquals(1,second.get("items").size());assertEquals(ids.get(20).longValue(),second.get("items").get(0).get("sport").get("id").asLong());
    }
}
