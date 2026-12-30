package com.competitionpartner;

import com.competitionpartner.modules.user.dto.PersonalSportVenueDtos;
import com.competitionpartner.modules.user.mapper.PersonalSportVenueMapper;
import com.competitionpartner.modules.user.service.PersonalSportVenueService;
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
    "app.personal-sport-venues.writes-per-minute=1000","app.personal-sport-venues.reads-per-minute=1000"})
class PersonalSportVenueApiIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired PersonalSportVenueService service;
    @Autowired com.competitionpartner.modules.matching.service.CityCatalogService cities;
    @Autowired com.competitionpartner.modules.matching.service.SportVenueService catalog;
    @MockitoSpyBean PersonalSportVenueMapper mapper;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>(), parents=new ArrayList<>();
    static final String PASSWORD="Synthetic-private-venue-password-42";

    @BeforeEach void isolated() {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));
        assertTrue(db.queryForObject("SELECT VERSION()",String.class).startsWith("8."));
    }
    @AfterEach void cleanup() {
        for(long user:users) {
            for(String table:List.of("user_sport_venue_choices","user_sport_venue_preferences",
                    "user_location_cities","user_location_preference_events","user_location_preferences","user_sport_matching_consents"))
                db.update("DELETE FROM "+table+" WHERE user_id=?",user);
        }
        for(long city:parents) {
            db.update("DELETE FROM matching_sport_venue_events WHERE city_id=?",city);
            db.update("DELETE FROM matching_sport_venues WHERE city_id=?",city);
            db.update("DELETE FROM matching_city_events WHERE city_id=?",city);
            db.update("DELETE FROM matching_cities WHERE id=?",city);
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
        var c=new Client(); c.token();String email="private-venue-"+UUID.randomUUID()+"@example.invalid";
        var r=c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","合成场地意愿用户","ageBand","ADULT"),true);
        assertEquals(201,r.statusCode(),r.body());c.user=data(r).get("id").asLong();users.add(c.user);
        for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);
        data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true));c.token();return c;
    }
    long city() {
        String name="合成城_"+UUID.randomUUID();
        db.update("INSERT INTO matching_cities(region_name,city_name,enabled,version,created_at,updated_at) VALUES('合成区域非正式词典',?,TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",name);
        long id=db.queryForObject("SELECT id FROM matching_cities WHERE city_name=?",Long.class,name);parents.add(id);return id;
    }
    long venue(long city,boolean enabled) {
        String code="P_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);
        db.update("INSERT INTO matching_sport_venues(city_id,code,name,enabled,version,created_at,updated_at) VALUES(?,?,'合成场地非正式词典',?,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",city,code,enabled);
        return db.queryForObject("SELECT id FROM matching_sport_venues WHERE city_id=? AND code=?",Long.class,city,code);
    }
    String path(long city) { return "/me/sport-venue-preferences/"+city; }
    Map<String,Object> input(long version,String mode,List<String> ids) { return Map.of("expectedVersion",version,"mode",mode,"venueIds",ids); }
    Map<String,Object> selected(long version,long... ids) { return input(version,"SELECTED",Arrays.stream(ids).mapToObj(Long::toString).toList()); }
    JsonNode data(HttpResponse<String> r) { assertTrue(r.statusCode()==200 || r.statusCode()==201,r.body());return json.readTree(r.body()).get("data"); }
    Set<String> fields(JsonNode n) { var names=new HashSet<String>();n.properties().forEach(e->names.add(e.getKey()));return names; }

    @Test void threeModesRemainPrivateAndDoNotGrantOrInferAnything()throws Exception {
        var c=account();long city=city(),p=venue(city,true);
        var initial=data(c.send("GET",path(city),null,false));assertEquals(0,initial.get("version").asLong());assertEquals("UNKNOWN",initial.get("mode").asText());assertEquals(Set.of("version","mode","city","venues"),fields(initial));
        assertEquals(0,data(c.send("GET","/me/sport-venue-preferences",null,false)).get("total").asInt());
        assertEquals("NONE",data(c.send("PUT",path(city),input(0,"NONE",List.of()),true)).get("mode").asText());
        var saved=data(c.send("PUT",path(city),selected(1,p),true));assertEquals(2,saved.get("version").asLong());assertEquals(Set.of("id","code","name","enabled"),fields(saved.get("venues").get(0)));
        assertEquals(Set.of("id","regionName","cityName","enabled"),fields(saved.get("city")));
        assertEquals("UNKNOWN",data(c.send("PUT",path(city),input(2,"UNKNOWN",List.of()),true)).get("mode").asText());
        for(String table:List.of("user_sport_matching_consents","user_location_preferences","user_sport_preferences"))assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE user_id=?",Integer.class,c.user));
        assertFalse(data(c.send("GET","/me",null,false)).get("discoverable").asBoolean());
    }
    @Test void onlyCurrentOwnerCanReadOrWriteNoAdminOverride()throws Exception {
        var owner=account();long city=city(),p=venue(city,true);data(owner.send("PUT",path(city),selected(0,p),true));
        assertEquals(401,new Client().send("GET",path(city),null,false).statusCode());assertEquals(403,owner.send("PUT",path(city),input(1,"NONE",List.of()),false).statusCode());
        for(var other:List.of(account(),account("ADMIN"))){assertEquals("UNKNOWN",data(other.send("GET",path(city),null,false)).get("mode").asText());assertEquals(0,data(other.send("GET","/me/sport-venue-preferences",null,false)).get("total").asInt());assertEquals(400,other.send("GET",path(city)+"?userId="+owner.user,null,false).statusCode());}
        assertEquals(1,data(owner.send("GET",path(city),null,false)).get("venues").size());
    }
    @Test void disabledUnsavedCityAndMissingCityAreUniform404()throws Exception {
        var c=account();long city=city();db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",city);
        for(long id:List.of(city,Long.MAX_VALUE)){assertEquals(404,c.send("GET",path(id),null,false).statusCode());assertEquals(404,c.send("PUT",path(id),input(0,"UNKNOWN",List.of()),true).statusCode());}
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_venue_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void invalidBodiesIdsAndQueriesNeverSave()throws Exception {
        var c=account();long city=city(),p=venue(city,true);
        var invalid=new ArrayList<Object>(List.of(input(0,"SELECTED",List.of()),input(0,"NONE",List.of(Long.toString(p))),input(0,"UNKNOWN",List.of("1")),selected(0,p,p),input(0,"SELECTED",Collections.nCopies(6,"1")),input(0,"SELECTED",List.of("01")),input(0,"SELECTED",List.of("9223372036854775808")),input(0,"ANY",List.of())));
        invalid.add(Map.of("expectedVersion","0","mode","NONE","venueIds",List.of()));invalid.add(Map.of("expectedVersion",0.5,"mode","NONE","venueIds",List.of()));invalid.add(Map.of("expectedVersion",0,"mode",true,"venueIds",List.of()));invalid.add(Map.of("expectedVersion",0,"mode","SELECTED","venueIds",List.of(p)));invalid.add(Map.of("expectedVersion",0,"mode","NONE","venueIds",List.of(),"useForMatching",true));
        for(Object body:invalid)assertEquals(400,c.send("PUT",path(city),body,true).statusCode());
        assertEquals(400,c.send("GET",path(city)+"?page=1",null,false).statusCode());assertEquals(400,c.send("PUT",path(city)+"?actorId=1",input(0,"NONE",List.of()),true).statusCode());
        for(String id:List.of("0","-1","01","9223372036854775808","abc"))assertEquals(400,c.send("GET","/me/sport-venue-preferences/"+id,null,false).statusCode());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_venue_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void fiveVenuesSortedAndDifferentCityRejected()throws Exception {
        var c=account();long city=city(),other=city();long[] ids=new long[5];for(int i=0;i<5;i++)ids[i]=venue(city,true);long wrong=venue(other,true);
        var saved=data(c.send("PUT",path(city),selected(0,ids[4],ids[2],ids[0],ids[3],ids[1]),true));assertEquals(5,saved.get("venues").size());for(int i=0;i<5;i++)assertEquals(ids[i],saved.get("venues").get(i).get("id").asLong());
        assertEquals(409,c.send("PUT",path(city),selected(1,wrong),true).statusCode());assertEquals(5,data(c.send("GET",path(city),null,false)).get("venues").size());
    }
    @Test void venueDisablePreservesSelectionAndAllowsExplicitClear()throws Exception {
        var c=account();long city=city(),p=venue(city,true);data(c.send("PUT",path(city),selected(0,p),true));db.update("UPDATE matching_sport_venues SET enabled=FALSE WHERE id=?",p);
        var read=data(c.send("GET",path(city),null,false));assertEquals(1,read.get("venues").size());assertFalse(read.get("venues").get(0).get("enabled").asBoolean());assertEquals(409,c.send("PUT",path(city),selected(1,p),true).statusCode());
        var cleared=data(c.send("PUT",path(city),input(1,"UNKNOWN",List.of()),true));assertEquals(2,cleared.get("version").asLong());assertEquals(0,cleared.get("venues").size());
    }
    @Test void cityDisablePreservesRecordsButOnlyClearRemainsAllowed()throws Exception {
        var c=account();long city=city(),p=venue(city,true);data(c.send("PUT",path(city),selected(0,p),true));db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",city);
        var read=data(c.send("GET",path(city),null,false));assertFalse(read.get("city").get("enabled").asBoolean());assertEquals(1,read.get("venues").size());assertEquals(1,data(c.send("GET","/me/sport-venue-preferences",null,false)).get("items").size());
        assertEquals(409,c.send("PUT",path(city),input(1,"NONE",List.of()),true).statusCode());assertEquals(409,c.send("PUT",path(city),selected(1,p),true).statusCode());data(c.send("PUT",path(city),input(1,"UNKNOWN",List.of()),true));
        db.update("UPDATE matching_cities SET enabled=TRUE WHERE id=?",city);assertEquals("UNKNOWN",data(c.send("GET",path(city),null,false)).get("mode").asText());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_matching_consents WHERE user_id=?",Integer.class,c.user));
    }
    @Test void versionsArePerCityAndOldRequestsCannotOverwrite()throws Exception {
        var c=account();long a=city(),b=city();data(c.send("PUT",path(a),input(0,"NONE",List.of()),true));data(c.send("PUT",path(b),input(0,"NONE",List.of()),true));
        assertEquals(409,c.send("PUT",path(a),input(0,"UNKNOWN",List.of()),true).statusCode());assertEquals(1,data(c.send("GET",path(b),null,false)).get("version").asLong());db.update("UPDATE user_sport_venue_preferences SET version=? WHERE user_id=? AND city_id=?",Long.MAX_VALUE,c.user,a);assertEquals(409,c.send("PUT",path(a),input(Long.MAX_VALUE,"UNKNOWN",List.of()),true).statusCode());
    }
    @Test void concurrentFirstSaveHasOneWinner()throws Exception {
        var c=account();long city=city();var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
        try{var x=pool.submit(()->{go.await();return c.send("PUT",path(city),input(0,"NONE",List.of()),true).statusCode();});var y=pool.submit(()->{go.await();return c.send("PUT",path(city),input(0,"UNKNOWN",List.of()),true).statusCode();});go.countDown();var codes=new ArrayList<>(List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
        assertEquals(1,db.queryForObject("SELECT version FROM user_sport_venue_preferences WHERE user_id=? AND city_id=?",Integer.class,c.user,city));
    }
    @Test void realForeignKeyFailureRollsBackClearAndVersion()throws Exception {
        var c=account();long city=city(),old=venue(city,true),next=venue(city,true);data(c.send("PUT",path(city),selected(0,old),true));
        doAnswer(i->{db.update("INSERT INTO user_sport_venue_choices VALUES(?,?,?)",c.user,city,Long.MAX_VALUE);return null;}).when(mapper).add(c.user,city,next);
        assertThrows(DataAccessException.class,()->service.save(c.user,city,new PersonalSportVenueDtos.Update(1L,PersonalSportVenueDtos.Mode.SELECTED,List.of(Long.toString(next)))));
        var read=data(c.send("GET",path(city),null,false));assertEquals(1,read.get("version").asLong());assertEquals(old,read.get("venues").get(0).get("id").asLong());
    }
    @Test void mysqlConstraintsRejectCrossCityDuplicatesAndInvalidModes()throws Exception {
        var c=account();long city=city(),other=city(),p=venue(city,true),wrong=venue(other,true);data(c.send("PUT",path(city),selected(0,p),true));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_sport_venue_choices VALUES(?,?,?)",c.user,city,wrong));assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_sport_venue_choices VALUES(?,?,?)",c.user,city,p));
        for(String update:List.of("mode='ANY'","version=0")){var e=assertThrows(DataAccessException.class,()->db.update("UPDATE user_sport_venue_preferences SET "+update+" WHERE user_id=?",c.user));assertEquals(3819,assertInstanceOf(java.sql.SQLException.class,e.getMostSpecificCause()).getErrorCode());}
    }
    @Test void venueDisableWaitsForSelectionCommit()throws Exception { lockingScenario(false); }
    @Test void cityDisableWaitsForSelectionCommit()throws Exception { lockingScenario(true); }
    void lockingScenario(boolean parent)throws Exception {
        var c=account();var admin=account("ADMIN");long city=city(),p=venue(city,true);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        doAnswer(i->{entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));db.update("DELETE FROM user_sport_venue_choices WHERE user_id=? AND city_id=?",c.user,city);return null;}).when(mapper).clear(c.user,city);
        try{var saved=pool.submit(()->service.save(c.user,city,new PersonalSportVenueDtos.Update(0L,PersonalSportVenueDtos.Mode.SELECTED,List.of(Long.toString(p)))));assertTrue(entered.await(10,TimeUnit.SECONDS));var started=new CountDownLatch(1);var disabled=pool.submit(()->{started.countDown();if(parent)cities.state(admin.user,city,new com.competitionpartner.modules.matching.dto.CityCatalogDtos.StateUpdate(1L,false,"合成停用城市"));else catalog.state(admin.user,city,p,new com.competitionpartner.modules.matching.dto.SportVenueDtos.StateUpdate(1L,false,"合成停用场地"));return true;});assertTrue(started.await(10,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->disabled.get(250,TimeUnit.MILLISECONDS));release.countDown();assertEquals(1,saved.get(10,TimeUnit.SECONDS).version());assertTrue(disabled.get(10,TimeUnit.SECONDS));assertEquals(1,data(c.send("GET",path(city),null,false)).get("venues").size());}finally{release.countDown();pool.shutdownNow();}
    }
    @Test void disabledAccountCannotReadOrWritePrivateData()throws Exception {
        var c=account();long city=city();data(c.send("PUT",path(city),input(0,"NONE",List.of()),true));db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.send("GET",path(city),null,false).statusCode());assertEquals(401,c.send("PUT",path(city),input(1,"UNKNOWN",List.of()),true).statusCode());assertEquals(1,db.queryForObject("SELECT version FROM user_sport_venue_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void ownSavedCityListHasStablePagesAndNoOtherUsersRows()throws Exception {
        var c=account();var ids=new ArrayList<Long>();for(int i=0;i<21;i++){long city=city();ids.add(city);data(c.send("PUT",path(city),input(0,"NONE",List.of()),true));}
        var first=data(c.send("GET","/me/sport-venue-preferences",null,false));var second=data(c.send("GET","/me/sport-venue-preferences?page=2",null,false));assertEquals(21,first.get("total").asInt());assertEquals(20,first.get("items").size());assertEquals(1,second.get("items").size());assertEquals(ids.get(20).longValue(),second.get("items").get(0).get("city").get("id").asLong());
        var admin=account("ADMIN");assertEquals(0,data(admin.send("GET","/me/sport-venue-preferences",null,false)).get("total").asInt());for(String q:List.of("?userId="+c.user,"?size=50","?page=0","?page=1&page=2"))assertEquals(400,c.send("GET","/me/sport-venue-preferences"+q,null,false).statusCode());
    }
    @Test void generalCityPreferenceNeitherCreatesNorChangesPrivateVenueData()throws Exception {
        var c=account();long city=city();data(c.send("PUT","/me/location-preference",Map.of("expectedVersion",0,"mode","SELECTED_CITIES","cityIds",List.of(Long.toString(city)),"useForMatching",false,"displaySummary",false),true));
        assertEquals(0,data(c.send("GET","/me/sport-venue-preferences",null,false)).get("total").asInt());assertEquals("UNKNOWN",data(c.send("GET",path(city),null,false)).get("mode").asText());data(c.send("PUT",path(city),input(0,"NONE",List.of()),true));var general=data(c.send("GET","/me/location-preference",null,false));assertEquals(1,general.get("version").asLong());assertFalse(general.get("useForMatching").asBoolean());assertEquals(1,general.get("cities").size());
    }
    @Test void openApiHasSeparatePrivateSchemasAndNoAuthorizationFields()throws Exception {
        var r=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,r.statusCode());var spec=json.readTree(r.body());var schemas=spec.get("components").get("schemas");for(String name:List.of("PersonalSportVenueMode","PersonalSportVenueUpdate","PersonalSportVenueItem","PersonalSportVenueCity","PersonalSportVenuePreference","PersonalSportVenuePage"))assertNotNull(schemas.get(name),name);assertNotNull(spec.get("paths").get("/api/v1/me/sport-venue-preferences/{city}").get("put"));assertEquals(Set.of("version","mode","city","venues"),fields(schemas.get("PersonalSportVenuePreference").get("properties")));
    }
}
