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

/** Real HTTP/cookies/CSRF/MySQL. Synthetic accounts; no actual matching, public summary or official eligibility is inferred. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
 "app.personal-location.reads-per-minute=1000","app.personal-location.writes-per-minute=1000"})
class PersonalLocationApiIT {
    String city(boolean enabled){String name="合成地点-"+UUID.randomUUID();db.update("INSERT INTO matching_cities(region_name,city_name,enabled,version,created_at,updated_at) VALUES(?,'合成城市',?,1,NOW(6),NOW(6))",name,enabled);long id=db.queryForObject("SELECT id FROM matching_cities WHERE region_name=?",Long.class,name);cityIds.add(id);return Long.toString(id);}
    HttpResponse<String> selected(Client c,long v,boolean use,boolean display,String... ids)throws Exception{var b=body(v,"SELECTED_CITIES",use,display);b.put("cityIds",List.of(ids));return c.send("PUT",PATH,b,true);}
    @Test void defaultsPrivateAndReadsDoNotInferLegacyCity()throws Exception{var c=account();db.update("UPDATE user_profiles SET city_code='旧文字' WHERE user_id=?",c.user);defaults(c.get());assertEquals(0,rows("user_location_preferences",c.user));}
    @Test void threeStatesAndFiveCitiesRoundTrip()throws Exception{var c=account();data(c.put(0,"ANY_CITY",false,false));var ids=new String[]{city(true),city(true),city(true),city(true),city(true)};var p=data(selected(c,1,false,false,ids));assertEquals(5,p.get("cities").size());assertEquals(p,c.get());data(c.put(2,"UNKNOWN",false,false));assertEquals(0,c.get().get("cities").size());}
    @Test void useDisplayAndRevocationAreIndependent()throws Exception{var c=account();String id=city(true);data(selected(c,0,true,false,id));data(selected(c,1,true,true,id));var p=data(selected(c,2,false,false,id));assertFalse(p.get("useForMatching").asBoolean());assertEquals(id,p.get("cities").get(0).get("id").asText());assertFalse(data(c.send("GET","/me/cooperation-preference",null,false)).get("useForMatching").asBoolean());}
    @Test void inconsistentGrantRejectsWholeSave()throws Exception{var c=account();assertEquals(400,c.put(0,"ANY_CITY",false,true).statusCode());defaults(c.get());data(c.put(0,"ANY_CITY",true,true));assertEquals(400,c.put(1,"ANY_CITY",false,true).statusCode());assertTrue(c.get().get("displaySummary").asBoolean());}
    @Test void cityIdsAndStatesAreStrict()throws Exception{var c=account();String id=city(true);for(String[] ids:new String[][]{{},{id,id},{"01"},{"0"},{"9223372036854775808"},{id,"2","3","4","5","6"}})assertEquals(400,selected(c,0,false,false,ids).statusCode());var b=body(0,"ANY_CITY",false,false);b.put("cityIds",List.of(id));assertEquals(400,c.send("PUT",PATH,b,true).statusCode());assertEquals(409,selected(c,0,false,false,city(false)).statusCode());assertEquals(409,selected(c,0,false,false,"9223372036854775807").statusCode());defaults(c.get());}
    @Test void numbersStringsNullsAndIdentityOverridesReject()throws Exception{var c=account();for(String field:List.of("expectedVersion","mode","cityIds","useForMatching","displaySummary")){var b=body(0,"ANY_CITY",false,false);b.put(field,field.equals("expectedVersion")?"0":1);assertEquals(400,c.send("PUT",PATH,b,true).statusCode());}var b=body(0,"ANY_CITY",false,false);b.put("userId",c.user);assertEquals(400,c.send("PUT",PATH,b,true).statusCode());b=body(0,"SELECTED_CITIES",false,false);b.put("cityIds",List.of(1));assertEquals(400,c.send("PUT",PATH,b,true).statusCode());assertEquals(400,c.send("GET",PATH+"?userId="+c.user,null,false).statusCode());}
    @Test void guestAndCsrfAndOtherUsersCannotReadPrivateChoice()throws Exception{var c=account();String id=city(true);data(selected(c,0,true,true,id));var other=account();defaults(other.get());assertEquals(401,new Client().send("GET",PATH,null,false).statusCode());assertEquals(403,c.send("PUT",PATH,body(1,"UNKNOWN",false,false),false).statusCode());assertEquals(404,c.send("GET","/users/"+c.user+"/location-preference",null,false).statusCode());}
    @Test void staleVersionAndDuplicateRequestsHaveOneEvent()throws Exception{var c=account();data(c.put(0,"ANY_CITY",false,false));assertEquals(409,c.put(0,"ANY_CITY",false,false).statusCode());assertEquals(1,rows("user_location_preference_events",c.user));}
    @Test void concurrentFirstWriteHasOneWinner()throws Exception{var c=account();var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);try{var a=pool.submit(()->{go.await();return c.put(0,"ANY_CITY",true,false).statusCode();});var b=pool.submit(()->{go.await();return c.put(0,"UNKNOWN",false,false).statusCode();});go.countDown();var codes=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(1,rows("user_location_preference_events",c.user));}finally{pool.shutdownNow();}}
    @Test void disabledCityStillAllowsGrantReductionButNotIncreaseOrContentChange()throws Exception{var c=account();String id=city(true);data(selected(c,0,true,true,id));db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",id);assertEquals(id,c.get().get("unavailableCityIds").get(0).asText());data(selected(c,1,true,false,id));assertEquals(409,selected(c,2,true,true,id).statusCode());data(selected(c,2,false,false,id));assertEquals(409,selected(c,3,true,false,id).statusCode());data(c.put(3,"UNKNOWN",false,false));}
    @Test void minorCanCloseBothGrantsAndKeepPrivateCities()throws Exception{var c=account();String id=city(true);data(selected(c,0,true,true,id));db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);assertEquals(403,selected(c,1,true,false,id).statusCode());db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",id);var p=data(selected(c,1,false,false,id));assertFalse(p.get("useForMatching").asBoolean());assertEquals(1,p.get("cities").size());}
    @Test void disabledAccountCannotWrite()throws Exception{var c=account();db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.put(0,"ANY_CITY",false,false).statusCode());}
    @Test void auditFailureRollsBackContentCityLinksVersionAndGrants()throws Exception{var c=account();String id=city(true);var before=data(selected(c,0,true,true,id));db.update("INSERT INTO user_location_preference_events VALUES(?,2,TRUE,FALSE,FALSE,NOW(6))",c.user);assertEquals(500,c.put(1,"UNKNOWN",false,false).statusCode());assertEquals(before,c.get());db.update("DELETE FROM user_location_preference_events WHERE user_id=? AND version=2",c.user);data(c.put(1,"UNKNOWN",false,false));}
    @Test void privateEventsContainNoCityHistory()throws Exception{var c=account();String id=city(true);data(selected(c,0,false,false,id));var columns=db.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='user_location_preference_events'",String.class);assertEquals(Set.of("user_id","version","content_changed","use_for_matching","display_summary","created_at"),new HashSet<>(columns));assertTrue(c.send("GET",PATH,null,false).headers().firstValue("Cache-Control").orElse("").contains("no-store"));}
    @Test void mysqlProtectsGrantRelationshipSlotsAndCityReferences()throws Exception{var c=account();String id=city(true);data(selected(c,0,false,false,id));assertThrows(DataAccessException.class,()->db.update("UPDATE user_location_preferences SET display_summary=TRUE,use_for_matching=FALSE WHERE user_id=?",c.user));assertThrows(DataAccessException.class,()->db.update("UPDATE user_location_cities SET slot=6 WHERE user_id=?",c.user));assertThrows(DataAccessException.class,()->db.update("DELETE FROM matching_cities WHERE id=?",id));db.update("UPDATE user_location_preferences SET version=? WHERE user_id=?",Long.MAX_VALUE,c.user);assertEquals(409,c.put(Long.MAX_VALUE,"ANY_CITY",false,false).statusCode());}
    @Test void openApiHasNoUserSelectorAndCorrectThreeStateContract()throws Exception{var r=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());var doc=json.readTree(r.body());var fields=doc.path("components").path("schemas").path("PersonalLocationUpdate").path("properties");assertEquals(5,fields.size());assertEquals(3,fields.path("mode").path("enum").size());assertFalse(fields.has("userId"));}
    static final String PATH="/me/location-preference",PASSWORD="Synthetic-personal-location-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource datasource;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    @BeforeEach void isolated()throws Exception{assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));try(Connection c=datasource.getConnection()){assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}}
    final List<Long> cityIds=new ArrayList<>();
    @AfterEach void cleanup(){for(long user:users)db.update("DELETE FROM user_location_preferences WHERE user_id=?",user);for(long id:cityIds)db.update("DELETE FROM matching_cities WHERE id=?",id);for(long user:users){db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}users.clear();}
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
        JsonNode get()throws Exception{return data(send("GET",PATH,null,false));}
        HttpResponse<String> put(long version,String mode,boolean use,boolean display)throws Exception{return send("PUT",PATH,body(version,mode,use,display),true);}
    }
    Client account()throws Exception{
        var c=new Client();c.token();c.email="personal-location-"+UUID.randomUUID()+"@example.invalid";
        var registered=c.send("POST","/auth/register",Map.of("email",c.email,"password",PASSWORD,"nickname","合成个人方式测试用户","ageBand","ADULT"),true);
        assertEquals(201,registered.statusCode(),registered.body());c.user=json.readTree(registered.body()).get("data").get("id").asLong();users.add(c.user);
        assertEquals(200,c.send("POST","/auth/login",Map.of("email",c.email,"password",PASSWORD),true).statusCode());c.token();return c;
    }
    Map<String,Object> body(long version,String mode,boolean use,boolean display){return new LinkedHashMap<>(Map.of("expectedVersion",version,"mode",mode,"cityIds",List.of(),"useForMatching",use,"displaySummary",display));}
    JsonNode data(HttpResponse<String> response){assertEquals(200,response.statusCode(),response.body());return json.readTree(response.body()).get("data");}
    // Registration uses HTTP201, so it deliberately does not use the data(200) assertion.
    int rows(String table,long user){return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE user_id=?",Integer.class,user);}
    void defaults(JsonNode p){assertEquals(0,p.get("version").asLong());assertEquals("UNKNOWN",p.get("mode").asText());assertFalse(p.get("useForMatching").asBoolean());assertFalse(p.get("displaySummary").asBoolean());assertEquals(6,p.size());}

}
