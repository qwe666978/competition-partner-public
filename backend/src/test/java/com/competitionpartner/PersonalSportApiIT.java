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

/** Real HTTP/cookies/CSRF/MySQL; all city labels and accounts are synthetic. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
 "app.personal-sport.reads-per-minute=1000","app.personal-sport.writes-per-minute=1000","app.sport-catalog.reads-per-minute=1000","app.sport-catalog.writes-per-minute=1000"})
class PersonalSportApiIT {
    static final String PASSWORD="Synthetic-city-catalog-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource datasource;
    @Autowired com.competitionpartner.modules.matching.service.SportCatalogService service;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean com.competitionpartner.modules.user.mapper.PersonalSportMapper mapper;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    @BeforeEach void isolated()throws Exception{assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));try(Connection c=datasource.getConnection()){assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}}
    final List<Long> cityIds=new ArrayList<>();
    @AfterEach void cleanup(){for(long user:users){db.update("DELETE FROM user_sport_choices WHERE user_id=?",user);db.update("DELETE FROM user_sport_preferences WHERE user_id=?",user);}for(long city:cityIds){db.update("DELETE FROM matching_sport_events WHERE sport_id=?",city);db.update("DELETE FROM matching_sports WHERE id=?",city);}for(long user:users){db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}users.clear();}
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
        var c=new Client();c.token();c.email="city-catalog-"+UUID.randomUUID()+"@example.invalid";
        var registered=c.send("POST","/auth/register",Map.of("email",c.email,"password",PASSWORD,"nickname","合成城市词典测试用户","ageBand","ADULT"),true);
        assertEquals(201,registered.statusCode(),registered.body());c.user=json.readTree(registered.body()).get("data").get("id").asLong();users.add(c.user);
        assertEquals(200,c.send("POST","/auth/login",Map.of("email",c.email,"password",PASSWORD),true).statusCode());c.token();return c;
    }

    Client admin()throws Exception{var c=account();db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",c.user);data(c.send("POST","/auth/login",Map.of("email",c.email,"password",PASSWORD),true));c.token();return c;}
    JsonNode data(HttpResponse<String> r){assertTrue(r.statusCode()==200 || r.statusCode()==201,r.body());return json.readTree(r.body()).get("data");}
    Map<String,Object> input(String region,String city){return Map.of("code",region,"name",city,"reason","合成词典测试，非正式城市资料");}
    JsonNode create(Client admin,String region,String city)throws Exception{var r=data(admin.send("POST","/admin/matching-sports",input(region,city),true));cityIds.add(r.get("id").asLong());return r;}
    JsonNode create(Client admin)throws Exception{return create(admin,"S_"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT),"合成运动");}
    Map<String,Object> state(long version,boolean enabled){return Map.of("expectedVersion",version,"enabled",enabled,"reason","合成启停操作，非人工核验完成");}
    String route(long id){return "/admin/matching-sports/"+id+"/state";}
    JsonNode publicList(String keyword)throws Exception{return data(new Client().send("GET","/matching-sports?keyword="+URLEncoder.encode(keyword,java.nio.charset.StandardCharsets.UTF_8),null,false));}

    Set<String> fields(JsonNode n){var names=new HashSet<String>();n.properties().forEach(e->names.add(e.getKey()));return names;}
    @Autowired com.competitionpartner.modules.user.service.PersonalSportService preferences;
    static final String PATH="/me/sport-preference";
    Map<String,Object> save(long v,String mode,List<String> ids){return Map.of("expectedVersion",v,"mode",mode,"sportIds",ids);}
    String enabled(Client admin)throws Exception{var row=create(admin);data(admin.send("PUT",route(row.get("id").asLong()),state(1,true),true));return row.get("id").asText();}
    @Test void privateLifecycleDoesNotGrantMatchingOrPublicAccess()throws Exception{
      var a=admin();String sport=enabled(a);var u=account();var initial=data(u.send("GET",PATH,null,false));assertEquals("UNKNOWN",initial.get("mode").asText());assertEquals(0,initial.get("version").asLong());
      var selected=data(u.send("PUT",PATH,save(0,"SELECTED",List.of(sport)),true));assertEquals(Set.of("version","mode","sports"),fields(selected));assertEquals(sport,selected.get("sports").get(0).get("id").asText());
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
      for(Object v:List.of("0",0.5,-1)){assertEquals(400,u.send("PUT",PATH,Map.of("expectedVersion",v,"mode","NONE","sportIds",List.of()),true).statusCode());}
      assertEquals(400,u.send("PUT",PATH,save(0,"SELECTED",List.of()),true).statusCode());
      assertEquals(400,u.send("PUT",PATH,save(0,"NONE",List.of("1")),true).statusCode());
      assertEquals(400,u.send("PUT",PATH,save(0,"SELECTED",List.of("1","1")),true).statusCode());
      assertEquals(400,u.send("PUT",PATH,save(0,"SELECTED",List.of("1","2","3","4","5","6")),true).statusCode());
      assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_preferences WHERE user_id=?",Integer.class,u.user));
    }
    @Test void disabledChoicesRemainPrivateAndCanBeCleared()throws Exception{
      var a=admin();String sport=enabled(a);var u=account();data(u.send("PUT",PATH,save(0,"SELECTED",List.of(sport)),true));
      data(a.send("PUT",route(Long.parseLong(sport)),state(2,false),true));
      assertFalse(data(u.send("GET",PATH,null,false)).get("sports").get(0).get("enabled").asBoolean());
      assertEquals(409,u.send("PUT",PATH,save(1,"SELECTED",List.of(sport)),true).statusCode());
      assertEquals(409,u.send("PUT",PATH,save(1,"SELECTED",List.of(Long.toString(Long.MAX_VALUE))),true).statusCode());
      data(u.send("PUT",PATH,save(1,"NONE",List.of()),true));
    }
    @Test void retriesAndConcurrentInitialSavesDoNotDuplicate()throws Exception{
      var u=account();var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
      try{var x=pool.submit(()->{go.await();return u.send("PUT",PATH,save(0,"NONE",List.of()),true).statusCode();});var y=pool.submit(()->{go.await();return u.send("PUT",PATH,save(0,"UNKNOWN",List.of()),true).statusCode();});go.countDown();var codes=new ArrayList<>(List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
      assertEquals(409,u.send("PUT",PATH,save(0,"NONE",List.of()),true).statusCode());assertEquals(1,db.queryForObject("SELECT version FROM user_sport_preferences WHERE user_id=?",Integer.class,u.user));
    }
    @Test void choiceInsertFailureRollsBackVersionAndOldSelection()throws Exception{
      var a=admin();String first=enabled(a),second=enabled(a);var u=account();data(u.send("PUT",PATH,save(0,"SELECTED",List.of(first)),true));
      org.mockito.Mockito.doThrow(new IllegalStateException("synthetic choice failure")).when(mapper).add(org.mockito.ArgumentMatchers.eq(u.user),org.mockito.ArgumentMatchers.anyLong());
      assertThrows(IllegalStateException.class,()->preferences.save(u.user,new com.competitionpartner.modules.user.dto.PersonalSportDtos.Update(1L,com.competitionpartner.modules.user.dto.PersonalSportDtos.Mode.SELECTED,List.of(second))));
      var current=data(u.send("GET",PATH,null,false));assertEquals(1,current.get("version").asLong());assertEquals(first,current.get("sports").get(0).get("id").asText());
    }
    @Test void exactlyFiveChoicesAreSortedWithoutExposingOtherUsers()throws Exception{
      var a=admin();var ids=new ArrayList<String>();for(int i=0;i<5;i++)ids.add(enabled(a));var u=account();
      var reversed=new ArrayList<>(ids);Collections.reverse(reversed);var result=data(u.send("PUT",PATH,save(0,"SELECTED",reversed),true));
      var actual=new ArrayList<String>();result.get("sports").forEach(s->actual.add(s.get("id").asText()));assertEquals(ids,actual);
      assertEquals(0,data(a.send("GET",PATH,null,false)).get("sports").size());
    }
    @Test void openApiUsesDistinctPrivateSportSchemas()throws Exception{
      var client=new Client();var response=client.send("GET","/unused",null,false);
      var docs=client.http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());
      assertEquals(200,docs.statusCode());var schemas=json.readTree(docs.body()).get("components").get("schemas");
      assertTrue(schemas.has("PersonalSportUpdate"));assertTrue(schemas.has("PersonalSportPreference"));assertTrue(schemas.has("PersonalSportItem"));
      assertEquals(Set.of("expectedVersion","mode","sportIds"),fields(schemas.get("PersonalSportUpdate").get("properties")));
      assertEquals(Set.of("version","mode","sports"),fields(schemas.get("PersonalSportPreference").get("properties")));
    }
}
