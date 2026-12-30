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
 "app.city-catalog.reads-per-minute=1000","app.city-catalog.writes-per-minute=1000"})
class CityCatalogApiIT {
    static final String PASSWORD="Synthetic-city-catalog-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource datasource;
    @Autowired com.competitionpartner.modules.matching.service.CityCatalogService service;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    @BeforeEach void isolated()throws Exception{assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));try(Connection c=datasource.getConnection()){assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}}
    final List<Long> cityIds=new ArrayList<>();
    @AfterEach void cleanup(){for(long city:cityIds){db.update("DELETE FROM matching_city_events WHERE city_id=?",city);db.update("DELETE FROM matching_cities WHERE id=?",city);}for(long user:users){db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}users.clear();}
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
    Map<String,Object> input(String region,String city){return Map.of("regionName",region,"cityName",city,"reason","合成词典测试，非正式城市资料");}
    JsonNode create(Client admin,String region,String city)throws Exception{var r=data(admin.send("POST","/admin/matching-cities",input(region,city),true));cityIds.add(r.get("id").asLong());return r;}
    JsonNode create(Client admin)throws Exception{return create(admin,"合成地区-"+UUID.randomUUID(),"合成城市");}
    Map<String,Object> state(long version,boolean enabled){return Map.of("expectedVersion",version,"enabled",enabled,"reason","合成启停操作，非人工核验完成");}
    String route(long id){return "/admin/matching-cities/"+id+"/state";}
    JsonNode publicList(String keyword)throws Exception{return data(new Client().send("GET","/matching-cities?keyword="+URLEncoder.encode(keyword,java.nio.charset.StandardCharsets.UTF_8),null,false));}

    Set<String> fields(JsonNode n){var names=new HashSet<String>();n.properties().forEach(e->names.add(e.getKey()));return names;}
    @Test void disabledByDefaultAndPublicProjectionIsMinimal()throws Exception{
        var a=admin();var city=create(a);long id=city.get("id").asLong();var key=city.get("regionName").asText();
        assertEquals(Set.of("id","regionName","cityName","enabled","version"),fields(city));assertFalse(city.get("enabled").asBoolean());assertEquals(1,city.get("version").asLong());assertEquals(0,publicList(key).get("total").asLong());
        var own=data(a.send("GET","/admin/matching-cities?keyword="+URLEncoder.encode(key,java.nio.charset.StandardCharsets.UTF_8),null,false));assertEquals(1,own.get("total").asLong());
        data(a.send("PUT",route(id),state(1,true),true));var pub=publicList(key);assertEquals(1,pub.get("total").asLong());assertEquals(Set.of("id","regionName","cityName"),fields(pub.get("items").get(0)));
        assertFalse(pub.toString().contains("reason"));assertFalse(pub.toString().contains("actor"));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM matching_city_events WHERE city_id=?",Integer.class,id));
    }
    @Test void disablingAndReenablingRetainsStableIdentity()throws Exception{
        var a=admin();var c=create(a);long id=c.get("id").asLong();String key=c.get("regionName").asText();
        for(int i=1;i<=3;i++){var r=data(a.send("PUT",route(id),state(i,i%2==1),true));assertEquals(c.get("id"),r.get("id"));assertEquals(c.get("cityName"),r.get("cityName"));assertEquals(i+1,r.get("version").asLong());assertEquals(i%2,publicList(key).get("total").asInt());}
        assertEquals(List.of("CREATED","ENABLED","DISABLED","ENABLED"),db.queryForList("SELECT action FROM matching_city_events WHERE city_id=? ORDER BY version",String.class,id));
    }
    @Test void guestUserAndModeratorCannotMaintainCatalog()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();var guest=new Client();guest.token();assertEquals(401,guest.send("GET","/admin/matching-cities",null,false).statusCode());assertEquals(401,guest.send("POST","/admin/matching-cities",input("合成","未授权"),true).statusCode());
        var user=account();for(String method:List.of("GET","POST","PUT")){var path=method.equals("PUT")?route(id):"/admin/matching-cities";Object body=method.equals("GET")?null:method.equals("PUT")?state(1,true):input("合成","未授权");assertEquals(403,user.send(method,path,body,true).statusCode());}
        db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'MODERATOR')",user.user);data(user.send("POST","/auth/login",Map.of("email",user.email,"password",PASSWORD),true));user.token();assertEquals(403,user.send("POST","/admin/matching-cities",input("合成","审核员不能维护"),true).statusCode());
    }
    @Test void csrfAndClientIdentityCannotBypassAuthorization()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();assertEquals(403,a.send("PUT",route(id),state(1,true),false).statusCode());assertEquals(403,a.send("POST","/admin/matching-cities",input("合成","无CSRF"),false).statusCode());
        var forged=new HashMap<String,Object>(input("合成","伪造"));forged.put("actorId",a.user);assertEquals(400,a.send("POST","/admin/matching-cities",forged,true).statusCode());
        assertEquals(400,a.send("PUT",route(id)+"?actorId="+a.user,state(1,true),true).statusCode());assertEquals(1,db.queryForObject("SELECT version FROM matching_cities WHERE id=?",Long.class,id));
    }
    @Test void labelsAreTrimmedAndDuplicatesDoNotAddHistory()throws Exception{
        var a=admin();String key="合成地区-"+UUID.randomUUID();var c=create(a," "+key+" "," 合成城市 ");long id=c.get("id").asLong();assertEquals(key,c.get("regionName").asText());assertEquals("合成城市",c.get("cityName").asText());
        var r=a.send("POST","/admin/matching-cities",input(key,"合成城市"),true);assertEquals(409,r.statusCode(),r.body());assertTrue(r.body().contains("CITY_DUPLICATE"));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_city_events WHERE city_id=?",Integer.class,id));
    }
    @Test void invalidLabelsAndExtraWriteFieldsAreRejected()throws Exception{
        var a=admin();for(String s:List.of(" ","x\u0000y","x\u200by","x".repeat(61))){assertEquals(400,a.send("POST","/admin/matching-cities",input(s,"合成"),true).statusCode());}
        for(String field:List.of("id","enabled","version","role")){var value=new HashMap<String,Object>(input("合成","不可写字段"));value.put(field,1);assertEquals(400,a.send("POST","/admin/matching-cities",value,true).statusCode());}
        var c=create(a);var body=new HashMap<String,Object>(state(1,true));body.put("cityName","改名");assertEquals(400,a.send("PUT",route(c.get("id").asLong()),body,true).statusCode());
    }
    @Test void queriesAndPathsHaveStrictBoundaries()throws Exception{
        var a=admin();for(String query:List.of("page=0","size=51","page=01","page=1&page=2","size=1.0","keyword=x&keyword=y","enabled=true","keyword="+"x".repeat(61),"page=9999999999")){assertEquals(400,a.send("GET","/matching-cities?"+query,null,false).statusCode(),query);}
        for(String path:List.of("0","01","-1","1.0","9223372036854775808")){assertEquals(400,a.send("PUT","/admin/matching-cities/"+path+"/state",state(1,true),true).statusCode(),path);}
        assertEquals(404,a.send("PUT",route(Long.MAX_VALUE),state(1,true),true).statusCode());
    }
    @Test void stateValuesAreStrictAndStaleVersionHasNoSideEffect()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();for(Object v:List.of("1",1.0,0,-1)){assertEquals(400,a.send("PUT",route(id),Map.of("expectedVersion",v,"enabled",true,"reason","合成"),true).statusCode());}
        for(Object v:List.of("true",1,"false")){assertEquals(400,a.send("PUT",route(id),Map.of("expectedVersion",1,"enabled",v,"reason","合成"),true).statusCode());}
        data(a.send("PUT",route(id),state(1,true),true));assertEquals(409,a.send("PUT",route(id),state(1,false),true).statusCode());assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM matching_city_events WHERE city_id=?",Integer.class,id));assertTrue(db.queryForObject("SELECT enabled FROM matching_cities WHERE id=?",Boolean.class,id));
    }
    @Test void keywordIsLiteralAndPagesAreStable()throws Exception{
        var a=admin();String key="合成%_"+UUID.randomUUID();for(String name:List.of("C","A","B")){long id=create(a,key,name).get("id").asLong();data(a.send("PUT",route(id),state(1,true),true));}
        var guest=new Client();String q="/matching-cities?keyword="+URLEncoder.encode(key,java.nio.charset.StandardCharsets.UTF_8)+"&size=2&page=";
        var p1=data(guest.send("GET",q+1,null,false));var p2=data(guest.send("GET",q+2,null,false));assertEquals(3,p1.get("total").asLong());assertEquals("A",p1.get("items").get(0).get("cityName").asText());assertEquals("B",p1.get("items").get(1).get("cityName").asText());assertEquals("C",p2.get("items").get(0).get("cityName").asText());assertEquals(0,publicList("' OR 1=1 --"+key).get("total").asLong());
    }
    @Test void concurrentStateUpdatesHaveOneWinner()throws Exception{
        var a=admin();var b=admin();long id=create(a).get("id").asLong();var ready=new CountDownLatch(2);var go=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{
            var jobs=new ArrayList<Future<Integer>>();for(var client:List.of(a,b))jobs.add(pool.submit(()->{ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));return client.send("PUT",route(id),state(1,true),true).statusCode();}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var codes=new ArrayList<Integer>();for(var job:jobs)codes.add(job.get(30,TimeUnit.SECONDS));Collections.sort(codes);assertEquals(List.of(200,409),codes);
        }finally{pool.shutdownNow();}assertEquals(2,db.queryForObject("SELECT version FROM matching_cities WHERE id=?",Long.class,id));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM matching_city_events WHERE city_id=?",Integer.class,id));
    }
    @Test void concurrentDuplicateCreationHasOneWinner()throws Exception{
        var a=admin();var b=admin();String key="合成并发-"+UUID.randomUUID();var ready=new CountDownLatch(2);var go=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{
            var jobs=new ArrayList<Future<HttpResponse<String>>>();for(var client:List.of(a,b))jobs.add(pool.submit(()->{ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));return client.send("POST","/admin/matching-cities",input(key,"合成"),true);}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var codes=new ArrayList<Integer>();for(var job:jobs){var r=job.get(30,TimeUnit.SECONDS);codes.add(r.statusCode());if(r.statusCode()==201)cityIds.add(data(r).get("id").asLong());}Collections.sort(codes);assertEquals(List.of(201,409),codes);
        }finally{pool.shutdownNow();}assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_cities WHERE region_name=?",Integer.class,key));
    }
    @Test void auditFailureRollsBackStateAndAllowsRetry()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();db.update("INSERT INTO matching_city_events VALUES(?,2,?,'ENABLED','合成故障注入',NOW(6))",id,a.user);
        assertEquals(500,a.send("PUT",route(id),state(1,true),true).statusCode());assertEquals(1,db.queryForObject("SELECT version FROM matching_cities WHERE id=?",Long.class,id));assertFalse(db.queryForObject("SELECT enabled FROM matching_cities WHERE id=?",Boolean.class,id));
        db.update("DELETE FROM matching_city_events WHERE city_id=? AND version=2",id);assertEquals(200,a.send("PUT",route(id),state(1,true),true).statusCode());
    }
    @Test void revokedAdminRoleIsCheckedAgainstCurrentDatabase()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();db.update("DELETE FROM user_roles WHERE user_id=? AND role='ADMIN'",a.user);assertEquals(401,a.send("GET","/admin/matching-cities",null,false).statusCode());assertEquals(401,a.send("PUT",route(id),state(1,true),true).statusCode());assertEquals(1,db.queryForObject("SELECT version FROM matching_cities WHERE id=?",Long.class,id));
    }
    @Test void publicMetadataRemainsReadableWithDisabledAccountCookie()throws Exception{
        var a=admin();var c=create(a);long id=c.get("id").asLong();data(a.send("PUT",route(id),state(1,true),true));db.update("UPDATE users SET status='DISABLED' WHERE id=?",a.user);assertEquals(200,a.send("GET","/matching-cities",null,false).statusCode());assertEquals(401,a.send("GET","/admin/matching-cities",null,false).statusCode());
    }
    @Test void serviceRechecksAdministratorEvenWithoutController()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();db.update("DELETE FROM user_roles WHERE user_id=? AND role='ADMIN'",a.user);
        var denied=assertThrows(com.competitionpartner.common.ApiException.class,()->service.state(a.user,id,new com.competitionpartner.modules.matching.dto.CityCatalogDtos.StateUpdate(1L,true,"合成")));assertEquals("ACCESS_DENIED",denied.code());assertEquals(1,db.queryForObject("SELECT version FROM matching_cities WHERE id=?",Long.class,id));
    }
    @Test void databaseProtectsNamesVersionsAndAuditReferences()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();assertThrows(DataAccessException.class,()->db.update("UPDATE matching_cities SET version=0 WHERE id=?",id));assertThrows(DataAccessException.class,()->db.update("UPDATE matching_cities SET enabled=2 WHERE id=?",id));assertThrows(DataAccessException.class,()->db.update("UPDATE matching_cities SET city_name=' ' WHERE id=?",id));assertThrows(DataAccessException.class,()->db.update("DELETE FROM matching_cities WHERE id=?",id));assertThrows(DataAccessException.class,()->db.update("INSERT INTO matching_city_events VALUES(?,2,?,'INVALID','合成',NOW(6))",id,a.user));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM matching_city_events e JOIN matching_cities c ON e.city_id=c.id WHERE c.id=? AND e.created_at=c.created_at",Integer.class,id));
    }
    @Test void maximumVersionDoesNotOverflowAndNoRenameOrDeleteApi()throws Exception{
        var a=admin();long id=create(a).get("id").asLong();db.update("UPDATE matching_cities SET version=? WHERE id=?",Long.MAX_VALUE,id);assertEquals(409,a.send("PUT",route(id),state(Long.MAX_VALUE,true),true).statusCode());
        assertTrue(Set.of(404,405).contains(a.send("DELETE","/admin/matching-cities/"+id,null,true).statusCode()));assertTrue(Set.of(404,405).contains(a.send("PUT","/admin/matching-cities/"+id,input("合成","改名"),true).statusCode()));
    }
    @Test void openApiUsesDistinctCatalogSchemas()throws Exception{
        var r=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,r.statusCode());var doc=json.readTree(r.body());assertTrue(doc.get("paths").has("/api/v1/matching-cities"));assertTrue(doc.get("components").get("schemas").has("CityCatalogAdminCity"));assertTrue(doc.get("components").get("schemas").has("CityCatalogStateUpdate"));
    }
}
