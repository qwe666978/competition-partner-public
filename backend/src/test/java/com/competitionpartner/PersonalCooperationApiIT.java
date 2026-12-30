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
 "app.personal-cooperation.reads-per-minute=1000","app.personal-cooperation.writes-per-minute=1000"})
class PersonalCooperationApiIT {
    static final String PATH="/me/cooperation-preference",PASSWORD="Synthetic-personal-cooperation-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource datasource;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    @BeforeEach void isolated()throws Exception{assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));try(Connection c=datasource.getConnection()){assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}}
    @AfterEach void cleanup(){for(long user:users){db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}users.clear();}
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
        var c=new Client();c.token();c.email="personal-cooperation-"+UUID.randomUUID()+"@example.invalid";
        var registered=c.send("POST","/auth/register",Map.of("email",c.email,"password",PASSWORD,"nickname","合成个人方式测试用户","ageBand","ADULT"),true);
        assertEquals(201,registered.statusCode(),registered.body());c.user=json.readTree(registered.body()).get("data").get("id").asLong();users.add(c.user);
        assertEquals(200,c.send("POST","/auth/login",Map.of("email",c.email,"password",PASSWORD),true).statusCode());c.token();return c;
    }
    Map<String,Object> body(long version,String mode,boolean use,boolean display){return new LinkedHashMap<>(Map.of("expectedVersion",version,"mode",mode,"useForMatching",use,"displaySummary",display));}
    JsonNode data(HttpResponse<String> response){assertEquals(200,response.statusCode(),response.body());return json.readTree(response.body()).get("data");}
    // Registration uses HTTP201, so it deliberately does not use the data(200) assertion.
    int rows(String table,long user){return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE user_id=?",Integer.class,user);}
    void defaults(JsonNode p){assertEquals(0,p.get("version").asLong());assertEquals("UNKNOWN",p.get("mode").asText());assertFalse(p.get("useForMatching").asBoolean());assertFalse(p.get("displaySummary").asBoolean());assertEquals(4,p.size());}

    @Test void defaultUnknownAndOffReadsDoNotCreateRowsOrInferLegacyData()throws Exception{
        var c=account();for(String mode:List.of("ONLINE","OFFLINE","HYBRID")){
            db.update("UPDATE user_match_preferences SET cooperation_mode=? WHERE user_id=?",mode,c.user);defaults(c.get());
        }assertEquals(0,rows("user_cooperation_preferences",c.user));assertEquals(0,rows("user_cooperation_preference_events",c.user));
    }
    @Test void allFourModesSavePrivatelyWithoutImplicitGrants()throws Exception{
        var c=account();long v=0;for(String mode:List.of("ONLINE_ONLY","OFFLINE_ONLY","BOTH_ACCEPTED","UNKNOWN")){
            var saved=data(c.put(v++,mode,false,false));assertEquals(v,saved.get("version").asLong());assertEquals(mode,saved.get("mode").asText());assertFalse(saved.get("useForMatching").asBoolean());assertFalse(saved.get("displaySummary").asBoolean());assertEquals(saved,c.get());
        }assertEquals(4,rows("user_cooperation_preference_events",c.user));
    }
    @Test void useAndDisplayRemainDistinctAndRevocationKeepsPrivateMode()throws Exception{
        var c=account();var used=data(c.put(0,"BOTH_ACCEPTED",true,false));assertFalse(used.get("displaySummary").asBoolean());
        var both=data(c.put(1,"BOTH_ACCEPTED",true,true));assertTrue(both.get("displaySummary").asBoolean());
        var off=data(c.put(2,"BOTH_ACCEPTED",false,false));assertEquals("BOTH_ACCEPTED",off.get("mode").asText());assertFalse(off.get("useForMatching").asBoolean());assertFalse(off.get("displaySummary").asBoolean());
    }
    @Test void inconsistentGrantOrRevocationRejectsWholeSave()throws Exception{
        var c=account();assertEquals(400,c.put(0,"ONLINE_ONLY",false,true).statusCode());defaults(c.get());assertEquals(0,rows("user_cooperation_preferences",c.user));
        var before=data(c.put(0,"BOTH_ACCEPTED",true,true));assertEquals(400,c.put(1,"OFFLINE_ONLY",false,true).statusCode());assertEquals(before,c.get());assertEquals(1,rows("user_cooperation_preference_events",c.user));
    }
    @Test void unknownMayBeAuthorizedButIsNeverFabricatedIntoKnownIntent()throws Exception{
        var c=account();var saved=data(c.put(0,"UNKNOWN",true,true));assertEquals("UNKNOWN",saved.get("mode").asText());assertEquals(4,saved.size());assertFalse(saved.has("score"));
    }
    @Test void originalProfileFourConsentsDiscoveryAndInvitationRemainUnchanged()throws Exception{
        var c=account();var original=data(c.send("GET","/me/matching-profile",null,false));var profile=data(c.send("GET","/me",null,false));
        var consent=data(c.send("GET","/me/matching-consent",null,false));var discovery=data(c.send("GET","/me/discovery-settings",null,false));var invitation=data(c.send("GET","/me/invitation-settings",null,false));
        data(c.put(0,"BOTH_ACCEPTED",true,true));data(c.put(1,"BOTH_ACCEPTED",false,false));
        assertEquals(original,data(c.send("GET","/me/matching-profile",null,false)));assertEquals(profile,data(c.send("GET","/me",null,false)));assertEquals(consent,data(c.send("GET","/me/matching-consent",null,false)));assertEquals(discovery,data(c.send("GET","/me/discovery-settings",null,false)));assertEquals(invitation,data(c.send("GET","/me/invitation-settings",null,false)));
    }
    @Test void oldPreferenceAndConsentWritesCannotClearOrGrantNewField()throws Exception{
        var c=account();data(c.send("PUT","/me/matching-consent",Map.of("expectedVersion",0,"useFields",List.of("PREFERENCES"),"displayFields",List.of("PREFERENCES")),true));defaults(c.get());
        var saved=data(c.put(0,"OFFLINE_ONLY",false,false));var old=data(c.send("GET","/me/matching-profile",null,false));
        var update=new LinkedHashMap<String,Object>();update.put("expectedVersion",old.get("version").asLong());update.put("timeZone","Asia/Shanghai");update.put("cooperationMode","HYBRID");update.put("goals",List.of());update.put("cooperationPreferences",List.of());update.put("availability",List.of());update.put("skills",List.of());
        data(c.send("PUT","/me/matching-profile",update,true));assertEquals(saved,c.get());
    }
    @Test void repeatedAndStaleVersionsDoNotOverwriteOrDuplicateAudit()throws Exception{
        var c=account();var saved=data(c.put(0,"ONLINE_ONLY",false,false));assertEquals(409,c.put(0,"ONLINE_ONLY",false,false).statusCode());assertEquals(409,c.put(0,"BOTH_ACCEPTED",true,true).statusCode());assertEquals(saved,c.get());assertEquals(1,rows("user_cooperation_preference_events",c.user));
    }
    @Test void correctVersionAllowsExplicitUnchangedSaveAsNewAudit()throws Exception{
        var c=account();data(c.put(0,"UNKNOWN",false,false));assertEquals(2,data(c.put(1,"UNKNOWN",false,false)).get("version").asLong());assertEquals(2,rows("user_cooperation_preference_events",c.user));assertEquals(0,db.queryForObject("SELECT SUM(mode_changed) FROM user_cooperation_preference_events WHERE user_id=?",Integer.class,c.user));
    }
    @Test void ordinaryUserAndAdminCannotSelectAnotherAccount()throws Exception{
        var owner=account();var other=account();db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",PASSWORD),true));other.token();
        var saved=data(owner.put(0,"ONLINE_ONLY",true,false));defaults(other.get());
        for(String field:List.of("userId","actorId","role","updatedAt")){
            var spoof=body(0,"UNKNOWN",false,false);spoof.put(field,field.equals("role")?"ADMIN":owner.user);assertEquals(400,other.send("PUT",PATH,spoof,true).statusCode());
        }assertEquals(400,other.send("GET",PATH+"?userId="+owner.user,null,false).statusCode());assertEquals(400,other.send("PUT",PATH+"?admin=true",body(0,"UNKNOWN",false,false),true).statusCode());assertEquals(saved,owner.get());assertEquals(0,rows("user_cooperation_preferences",other.user));
        assertEquals(404,other.send("GET","/admin/users/"+owner.user+"/cooperation-preference",null,false).statusCode());
    }
    @Test void sessionCsrfQueryAndMissingFieldsCannotBeBypassed()throws Exception{
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET",PATH,null,false).statusCode());assertEquals(401,guest.put(0,"UNKNOWN",false,false).statusCode());
        var c=account();assertEquals(403,c.send("PUT",PATH,body(0,"UNKNOWN",false,false),false).statusCode());
        for(String field:List.of("expectedVersion","mode","useForMatching","displaySummary")){
            var missing=body(0,"UNKNOWN",false,false);missing.remove(field);assertEquals(400,c.send("PUT",PATH,missing,true).statusCode());
            var nullable=body(0,"UNKNOWN",false,false);nullable.put(field,null);assertEquals(400,c.send("PUT",PATH,nullable,true).statusCode());
        }assertEquals(400,c.send("GET",PATH+"?x=1&x=2",null,false).statusCode());defaults(c.get());
    }
    @Test void numbersBooleansCollectionsAndLegacyModesAreNotEnums()throws Exception{
        var c=account();for(Object mode:List.of(0,1,true,List.of("ONLINE_ONLY"),Map.of("mode","BOTH_ACCEPTED"),"HYBRID","EITHER","BOTH_REQUIRED","both_accepted","")){
            var bad=body(0,"UNKNOWN",false,false);bad.put("mode",mode);assertEquals(400,c.send("PUT",PATH,bad,true).statusCode(),bad.toString());
        }defaults(c.get());assertEquals(0,rows("user_cooperation_preferences",c.user));
    }
    @Test void booleansMustBeActualJsonBooleansAndVersionAnInteger()throws Exception{
        var c=account();for(String field:List.of("useForMatching","displaySummary"))for(Object value:List.of("false","true",0,1,List.of(),Map.of())){
            var bad=body(0,"UNKNOWN",false,false);bad.put(field,value);assertEquals(400,c.send("PUT",PATH,bad,true).statusCode());
        }for(Object version:List.of(-1,.5,0.0,"0",true,new java.math.BigInteger("9223372036854775808"))){var bad=body(0,"UNKNOWN",false,false);bad.put("expectedVersion",version);assertEquals(400,c.send("PUT",PATH,bad,true).statusCode());}defaults(c.get());
    }
    @Test void teenCannotOpenOrRetainGrantButCanCloseAndKeepPrivateChoice()throws Exception{
        var c=account();data(c.put(0,"BOTH_ACCEPTED",true,true));db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);
        assertEquals(403,c.put(1,"ONLINE_ONLY",true,false).statusCode());assertEquals(1,c.get().get("version").asLong());
        var off=data(c.put(1,"BOTH_ACCEPTED",false,false));assertEquals("BOTH_ACCEPTED",off.get("mode").asText());assertFalse(off.get("displaySummary").asBoolean());
    }
    @Test void teenCanSavePrivatelyFromDefaultWithoutOpeningAnyRegistrationFlow()throws Exception{
        var c=account();db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);defaults(c.get());var privateOnly=data(c.put(0,"ONLINE_ONLY",false,false));assertEquals("ONLINE_ONLY",privateOnly.get("mode").asText());assertEquals(403,c.put(1,"ONLINE_ONLY",true,false).statusCode());assertEquals(privateOnly,c.get());
    }
    @Test void exhaustedVersionDoesNotOverflow()throws Exception{
        var c=account();data(c.put(0,"UNKNOWN",false,false));db.update("UPDATE user_cooperation_preferences SET version=? WHERE user_id=?",Long.MAX_VALUE,c.user);assertEquals(409,c.put(Long.MAX_VALUE,"ONLINE_ONLY",false,false).statusCode());assertEquals(Long.MAX_VALUE,c.get().get("version").asLong());assertEquals(1,rows("user_cooperation_preference_events",c.user));
    }
    @Test void concurrentFirstWritesProduceOnePreferenceAndOneEvent()throws Exception{var c=account();race(c,0);assertEquals(1,c.get().get("version").asLong());assertEquals(1,rows("user_cooperation_preferences",c.user));assertEquals(1,rows("user_cooperation_preference_events",c.user));}
    @Test void concurrentUpdatesProduceOneNewVersionAndEvent()throws Exception{var c=account();data(c.put(0,"UNKNOWN",false,false));race(c,1);assertEquals(2,c.get().get("version").asLong());assertEquals(2,rows("user_cooperation_preference_events",c.user));}
    void race(Client c,long version)throws Exception{
        var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return c.put(version,"ONLINE_ONLY",false,false).statusCode();});var b=pool.submit(()->{start.await();return c.put(version,"BOTH_ACCEPTED",true,true).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
    }
    void collide(Client c,long version){db.update("INSERT INTO user_cooperation_preference_events VALUES(?,?,FALSE,FALSE,FALSE,UTC_TIMESTAMP(6))",c.user,version);}
    @Test void auditFailureRollsBackFirstCreationAndOriginalVersionCanRetry()throws Exception{
        var c=account();collide(c,1);assertEquals(500,c.put(0,"BOTH_ACCEPTED",true,true).statusCode());assertEquals(0,rows("user_cooperation_preferences",c.user));defaults(c.get());db.update("DELETE FROM user_cooperation_preference_events WHERE user_id=?",c.user);assertEquals(1,data(c.put(0,"BOTH_ACCEPTED",true,true)).get("version").asLong());
    }
    @Test void auditFailureRollsBackModeBothGrantsAndVersion()throws Exception{
        var c=account();var before=data(c.put(0,"ONLINE_ONLY",true,true));collide(c,2);assertEquals(500,c.put(1,"OFFLINE_ONLY",false,false).statusCode());assertEquals(before,c.get());db.update("DELETE FROM user_cooperation_preference_events WHERE user_id=? AND version=2",c.user);assertEquals(2,data(c.put(1,"OFFLINE_ONLY",false,false)).get("version").asLong());
    }
    @Test void auditUsesOneServerTimestampAndDoesNotCopyPrivateModeOrOtherFields()throws Exception{
        var c=account();data(c.put(0,"BOTH_ACCEPTED",true,true));assertEquals(db.queryForObject("SELECT updated_at FROM user_cooperation_preferences WHERE user_id=?",java.sql.Timestamp.class,c.user),db.queryForObject("SELECT created_at FROM user_cooperation_preference_events WHERE user_id=?",java.sql.Timestamp.class,c.user));assertTrue(db.queryForObject("SELECT mode_changed FROM user_cooperation_preference_events WHERE user_id=?",Boolean.class,c.user));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_cooperation_preference_events' AND column_name IN ('mode','email','selection_json')",Integer.class));
    }
    @Test void sqlConstraintsRejectInvalidModeGrantsVersionsAndMissingUsers()throws Exception{
        var c=account();data(c.put(0,"UNKNOWN",false,false));
        for(String clause:List.of("mode='HYBRID'","mode='both_accepted'","use_for_matching=2","display_summary=1","version=0"))assertCheck(()->db.update("UPDATE user_cooperation_preferences SET "+clause+" WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_cooperation_preferences VALUES(9223372036854775807,1,'UNKNOWN',FALSE,FALSE,UTC_TIMESTAMP(6))"));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO user_cooperation_preferences VALUES(?,1,'UNKNOWN',FALSE,FALSE,UTC_TIMESTAMP(6))",c.user));
        assertCheck(()->db.update("UPDATE user_cooperation_preference_events SET mode_changed=2 WHERE user_id=?",c.user));assertCheck(()->db.update("UPDATE user_cooperation_preference_events SET display_summary=1 WHERE user_id=?",c.user));
    }
    void assertCheck(org.junit.jupiter.api.function.Executable action){var e=assertThrows(DataAccessException.class,action);assertTrue(e.getMostSpecificCause() instanceof java.sql.SQLException);assertEquals(3819,((java.sql.SQLException)e.getMostSpecificCause()).getErrorCode());}
    @Test void logoutOldCsrfAndDisabledAccountCannotAccess()throws Exception{
        var c=account();data(c.put(0,"ONLINE_ONLY",false,false));assertEquals(204,c.send("POST","/auth/logout",null,true).statusCode());assertEquals(401,c.send("GET",PATH,null,false).statusCode());assertEquals(403,c.put(1,"BOTH_ACCEPTED",true,true).statusCode());c.token();assertEquals(401,c.put(1,"BOTH_ACCEPTED",true,true).statusCode());
        var disabled=account();db.update("UPDATE users SET status='DISABLED' WHERE id=?",disabled.user);assertEquals(401,disabled.send("GET",PATH,null,false).statusCode());assertEquals(401,disabled.put(0,"ONLINE_ONLY",false,false).statusCode());assertEquals(0,rows("user_cooperation_preferences",disabled.user));
    }
    @Test void readsAndWritesAreNoStoreAndHaveOnlyFourSelfFields()throws Exception{
        var c=account();for(var response:List.of(c.send("GET",PATH,null,false),c.put(0,"BOTH_ACCEPTED",true,true))){assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));assertEquals(4,data(response).size());}
        assertEquals(404,c.send("GET","/users/"+c.user+"/cooperation-preference",null,false).statusCode());assertFalse(data(c.send("GET","/me",null,false)).has("cooperationPreference"));
    }
    @Test void uncommittedPreferenceUpdateCannotLeakThroughRead()throws Exception{
        var c=account();var before=data(c.put(0,"ONLINE_ONLY",false,false));
        try(var connection=datasource.getConnection()){
            connection.setAutoCommit(false);try(var statement=connection.prepareStatement("UPDATE user_cooperation_preferences SET version=2,mode='BOTH_ACCEPTED',use_for_matching=TRUE,display_summary=TRUE WHERE user_id=?")){statement.setLong(1,c.user);statement.executeUpdate();}
            try{assertEquals(before,c.get());}finally{connection.rollback();}
        }assertEquals(before,c.get());
    }
    @Test void openApiPublishesFourModesTwoFlagsAndNoUserSelector()throws Exception{
        var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());var api=json.readTree(response.body());var path=api.path("paths").path("/api/v1/me/cooperation-preference");assertTrue(path.has("get"));assertTrue(path.has("put"));var fields=api.path("components").path("schemas").path("PersonalCooperationUpdate").path("properties");assertEquals(4,fields.size());assertEquals(4,fields.path("mode").path("enum").size());assertFalse(fields.has("userId"));assertTrue(fields.has("useForMatching"));assertTrue(fields.has("displaySummary"));
    }
}
