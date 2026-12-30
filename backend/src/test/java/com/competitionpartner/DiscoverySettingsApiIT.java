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

/** Real HTTP/session/CSRF/MySQL, with explicitly synthetic accounts in the dedicated test schema. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
 "app.discovery-settings.reads-per-minute=1000","app.discovery-settings.writes-per-minute=1000"})
class DiscoverySettingsApiIT {
    static final String PATH="/me/discovery-settings",PASSWORD="Synthetic-discovery-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource datasource;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    @BeforeEach void isolated()throws Exception {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));
        try(Connection c=datasource.getConnection()){assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}
    }
    @AfterEach void cleanup(){for(long user:users){db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}users.clear();}
    final class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        String csrf,email;long user;
        HttpResponse<String> send(String method,String path,Object body,boolean token)throws Exception {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(java.time.Duration.ofSeconds(20));
            if(token && csrf!=null)request.header("X-CSRF-TOKEN",csrf);
            if(body!=null)request.header("Content-Type","application/json");
            return http.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        void token()throws Exception{csrf=data(send("GET","/auth/csrf",null,false)).get("token").asText();}
        JsonNode get()throws Exception{return data(send("GET",PATH,null,false));}
        HttpResponse<String> put(long version,boolean enabled)throws Exception{return send("PUT",PATH,body(version,enabled),true);}
    }
    Client account()throws Exception {
        var c=new Client();c.token();c.email="discovery-"+UUID.randomUUID()+"@example.test";
        var registered=c.send("POST","/auth/register",Map.of("email",c.email,"password",PASSWORD,"nickname","合成发现设置测试","ageBand","ADULT"),true);
        assertEquals(201,registered.statusCode(),registered.body());c.user=json.readTree(registered.body()).get("data").get("id").asLong();users.add(c.user);
        assertEquals(200,c.send("POST","/auth/login",Map.of("email",c.email,"password",PASSWORD),true).statusCode());c.token();return c;
    }
    JsonNode data(HttpResponse<String> response)throws Exception{assertEquals(200,response.statusCode(),response.body());return json.readTree(response.body()).get("data");}
    Map<String,Object> body(long version,boolean enabled){return Map.of("expectedVersion",version,"enabled",enabled);}
    int events(long user){return db.queryForObject("SELECT COUNT(*) FROM user_discovery_events WHERE user_id=?",Integer.class,user);}
    void state(JsonNode value,long version,boolean enabled){assertEquals(2,value.size());assertEquals(version,value.get("version").asLong());assertEquals(enabled,value.get("enabled").asBoolean());}

    @Test void defaultIsOffAndRepeatedReadsNeverWrite()throws Exception {
        var c=account();state(c.get(),0,false);state(c.get(),0,false);assertEquals(0,events(c.user));
        assertNull(db.queryForObject("SELECT discovery_updated_at FROM user_profiles WHERE user_id=?",java.sql.Timestamp.class,c.user));
    }
    @Test void enableAndDisablePersistAndMeReflectsTheSameFlag()throws Exception {
        var c=account();state(data(c.put(0,true)),1,true);state(c.get(),1,true);
        assertTrue(data(c.send("GET","/me",null,false)).get("discoverable").asBoolean());
        state(data(c.put(1,false)),2,false);state(c.get(),2,false);assertEquals(2,events(c.user));
        assertFalse(data(c.send("GET","/me",null,false)).get("discoverable").asBoolean());
    }
    @Test void discoveryNeverChangesInvitationsConsentOrPrivateProfile()throws Exception {
        var c=account();var me=data(c.send("GET","/me",null,false));var profile=data(c.send("GET","/me/matching-profile",null,false));
        var invitation=data(c.send("GET","/me/invitation-settings",null,false));var consent=data(c.send("GET","/me/matching-consent",null,false));
        data(c.put(0,true));data(c.put(1,false));
        assertEquals(me,data(c.send("GET","/me",null,false)));assertEquals(profile,data(c.send("GET","/me/matching-profile",null,false)));
        assertEquals(invitation,data(c.send("GET","/me/invitation-settings",null,false)));assertEquals(consent,data(c.send("GET","/me/matching-consent",null,false)));
        assertEquals("PRIVATE",me.get("visibility").asText());
    }
    @Test void storedFlagIsReadWithoutFabricatingGrantHistory()throws Exception {
        var c=account();db.update("UPDATE user_profiles SET discoverable=TRUE WHERE user_id=?",c.user);
        state(c.get(),0,true);assertEquals(0,events(c.user));state(data(c.put(0,false)),1,false);
    }
    @Test void adminAndOtherUserCannotSelectAnotherOwner()throws Exception {
        var owner=account();var other=account();data(owner.put(0,true));db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",other.user);
        assertEquals(200,other.send("POST","/auth/login",Map.of("email",other.email,"password",PASSWORD),true).statusCode());other.token();
        assertTrue(data(other.send("GET","/me",null,false)).get("roles").toString().contains("ADMIN"));
        for(String name:List.of("userId","actorId","role","version","updatedAt")){
            var spoof=new LinkedHashMap<>(body(0,false));spoof.put(name,name.equals("role")?"ADMIN":owner.user);
            assertEquals(400,other.send("PUT",PATH,spoof,true).statusCode());
        }
        assertEquals(400,other.send("GET",PATH+"?userId="+owner.user,null,false).statusCode());
        assertEquals(400,other.send("PUT",PATH+"?role=ADMIN",body(0,false),true).statusCode());
        assertEquals(404,other.send("GET",PATH+"/"+owner.user,null,false).statusCode());
        state(owner.get(),1,true);state(other.get(),0,false);assertEquals(0,events(other.user));
    }
    @Test void sessionAndCsrfAreRequired()throws Exception {
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET",PATH,null,false).statusCode());assertEquals(401,guest.put(0,true).statusCode());
        var c=account();assertEquals(403,c.send("PUT",PATH,body(0,true),false).statusCode());state(c.get(),0,false);assertEquals(0,events(c.user));
    }
    @Test void incompleteNegativeAndFractionalVersionsAreRejected()throws Exception {
        var c=account();
        for(Object value:List.of(Map.of("expectedVersion",0),Map.of("enabled",true),body(-1,true),Map.of("expectedVersion",0.5,"enabled",true))){
            assertEquals(400,c.send("PUT",PATH,value,true).statusCode());
        }
        var nulls=new LinkedHashMap<>(body(0,true));nulls.put("expectedVersion",null);assertEquals(400,c.send("PUT",PATH,nulls,true).statusCode());
        nulls=new LinkedHashMap<>(body(0,true));nulls.put("enabled",null);assertEquals(400,c.send("PUT",PATH,nulls,true).statusCode());
        state(c.get(),0,false);assertEquals(0,events(c.user));
    }
    @Test void permissionMustBeLiteralBooleanNeverStringOrNumber()throws Exception {
        var c=account();for(Object enabled:List.of("true","false",1,0,List.of(true),Map.of("value",true)))
            assertEquals(400,c.send("PUT",PATH,Map.of("expectedVersion",0,"enabled",enabled),true).statusCode());
        state(c.get(),0,false);assertEquals(0,events(c.user));
    }
    @Test void staleAndRepeatedRequestsCannotOverwriteOrDuplicateAudit()throws Exception {
        var c=account();data(c.put(0,true));assertEquals(409,c.put(0,true).statusCode());assertEquals(409,c.put(0,false).statusCode());state(c.get(),1,true);assertEquals(1,events(c.user));
    }
    @Test void sameSelectionWithCurrentVersionRecordsOneNewExplicitSave()throws Exception {
        var c=account();state(data(c.put(0,false)),1,false);state(data(c.put(1,false)),2,false);assertEquals(2,events(c.user));
    }
    @Test void teenCannotEnableButCanExplicitlyRemainClosed()throws Exception {
        var c=account();db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);
        assertEquals(403,c.put(0,true).statusCode());state(c.get(),0,false);state(data(c.put(0,false)),1,false);assertEquals(1,events(c.user));
    }
    @Test void teenMayRevokeAPreviousAdultGrant()throws Exception {
        var c=account();data(c.put(0,true));db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);
        assertEquals(403,c.put(1,true).statusCode());state(c.get(),1,true);state(data(c.put(1,false)),2,false);
    }
    @Test void concurrentSameVersionHasOnlyOneWinnerAndAudit()throws Exception {
        var c=account();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            var first=pool.submit(()->{start.await();return c.put(0,true).statusCode();});var second=pool.submit(()->{start.await();return c.put(0,false).statusCode();});start.countDown();
            var codes=new ArrayList<>(List.of(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);
            assertEquals(1,events(c.user));var stored=c.get();assertEquals(1,stored.get("version").asLong());
            assertEquals(stored.get("enabled").asBoolean(),db.queryForObject("SELECT enabled FROM user_discovery_events WHERE user_id=?",Boolean.class,c.user));
        }finally{pool.shutdownNow();}
    }
    void collide(Client c,long version){db.update("INSERT INTO user_discovery_events(user_id,version,enabled,created_at) VALUES(?,?,TRUE,UTC_TIMESTAMP(6))",c.user,version);}
    @Test void auditFailureRollsBackEnablingAndAllowsSameVersionRetry()throws Exception {
        var c=account();collide(c,1);assertEquals(500,c.put(0,true).statusCode());state(c.get(),0,false);
        assertNull(db.queryForObject("SELECT discovery_updated_at FROM user_profiles WHERE user_id=?",java.sql.Timestamp.class,c.user));
        db.update("DELETE FROM user_discovery_events WHERE user_id=?",c.user);state(data(c.put(0,true)),1,true);assertEquals(1,events(c.user));
    }
    @Test void auditFailureAlsoRollsBackRevocation()throws Exception {
        var c=account();data(c.put(0,true));collide(c,2);assertEquals(500,c.put(1,false).statusCode());state(c.get(),1,true);
        db.update("DELETE FROM user_discovery_events WHERE user_id=? AND version=2",c.user);state(data(c.put(1,false)),2,false);
    }
    @Test void versionExhaustionCannotOverflowOrWriteAudit()throws Exception {
        var c=account();db.update("UPDATE user_profiles SET discovery_version=? WHERE user_id=?",Long.MAX_VALUE,c.user);
        assertEquals(409,c.put(Long.MAX_VALUE,true).statusCode());state(c.get(),Long.MAX_VALUE,false);assertEquals(0,events(c.user));
    }
    @Test void mysqlEnforcesBooleanVersionForeignKeyAndAuditUniqueness()throws Exception {
        var c=account();data(c.put(0,true));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_profiles SET discoverable=2 WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_profiles SET discovery_version=-1 WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->collide(c,1));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_discovery_events VALUES(?,0,TRUE,UTC_TIMESTAMP(6))",c.user));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_discovery_events VALUES(?,2,2,UTC_TIMESTAMP(6))",c.user));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_discovery_events VALUES(-1,1,TRUE,UTC_TIMESTAMP(6))"));
        state(c.get(),1,true);
    }
    @Test void minimalResponsesAreNotCacheableAndRejectAllQueryParameters()throws Exception {
        var c=account();for(var response:List.of(c.send("GET",PATH,null,false),c.put(0,false))){assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));assertEquals(2,data(response).size());}
        assertEquals(400,c.send("GET",PATH+"?x=1&x=2",null,false).statusCode());
    }
    @Test void serverTimestampMatchesAuditAndCannotBeProvidedByClient()throws Exception {
        var c=account();data(c.put(0,true));
        assertEquals(db.queryForObject("SELECT discovery_updated_at FROM user_profiles WHERE user_id=?",java.sql.Timestamp.class,c.user),db.queryForObject("SELECT created_at FROM user_discovery_events WHERE user_id=?",java.sql.Timestamp.class,c.user));
        var spoof=new LinkedHashMap<>(body(1,false));spoof.put("updatedAt","2000-01-01T00:00:00Z");assertEquals(400,c.send("PUT",PATH,spoof,true).statusCode());state(c.get(),1,true);
    }
    @Test void logoutCannotReadSettingsAndDisabledAccountCannotWrite()throws Exception {
        var c=account();assertEquals(204,c.send("POST","/auth/logout",null,true).statusCode());assertEquals(401,c.send("GET",PATH,null,false).statusCode());
        var disabled=account();db.update("UPDATE users SET status='DISABLED' WHERE id=?",disabled.user);
        assertEquals(401,disabled.send("GET",PATH,null,false).statusCode());assertEquals(401,disabled.put(0,true).statusCode());assertEquals(0,events(disabled.user));
    }
    @Test void profileUpdateAndDiscoveryUpdateUseIndependentVersions()throws Exception {
        var c=account();data(c.put(0,true));var me=data(c.send("GET","/me",null,false));assertEquals(0,me.get("version").asLong());
        var update=new LinkedHashMap<String,Object>();for(String key:List.of("school","major","cityCode","bio","background"))update.put(key,null);
        update.put("nickname","合成资料更新测试");update.put("expectedVersion",0);
        assertEquals(1,data(c.send("PATCH","/me",update,true)).get("version").asLong());state(c.get(),1,true);
        data(c.put(1,false));assertEquals(1,data(c.send("GET","/me",null,false)).get("version").asLong());
        update.put("expectedVersion",1);update.put("discoverable",true);assertEquals(400,c.send("PATCH","/me",update,true).statusCode());state(c.get(),2,false);
    }
    @Test void enablingOneAccountNeverChangesNewAccountDefaults()throws Exception {
        var owner=account();data(owner.put(0,true));var other=account();state(other.get(),0,false);assertEquals(0,events(other.user));state(owner.get(),1,true);
    }
}
