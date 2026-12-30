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

/** Real HTTP/cookies/CSRF/MySQL. No candidate API or implicit permission from these test accounts. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
 "app.matching-consent.reads-per-minute=1000","app.matching-consent.writes-per-minute=1000"})
class MatchingConsentApiIT {
    static final String PATH="/me/matching-consent",PASSWORD="Synthetic-consent-test-password-42";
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
        HttpResponse<String> put(long version,List<String> use,List<String> display)throws Exception{return send("PUT",PATH,body(version,use,display),true);}
    }
    Client account()throws Exception{
        var c=new Client();c.token();String email="consent-"+UUID.randomUUID()+"@example.test";c.email=email;
        var registered=c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","合成授权测试用户","ageBand","ADULT"),true);
        assertEquals(201,registered.statusCode(),registered.body());c.user=json.readTree(registered.body()).get("data").get("id").asLong();users.add(c.user);
        assertEquals(200,c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true).statusCode());c.token();return c;
    }
    Map<String,Object> body(long version,List<String> use,List<String> display){return Map.of("expectedVersion",version,"useFields",use,"displayFields",display);}
    JsonNode data(HttpResponse<String> response){assertEquals(200,response.statusCode(),response.body());return json.readTree(response.body()).get("data");}
    // Registration uses HTTP201, so it deliberately does not use the data(200) assertion.
    int rows(String table,long user){return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE user_id=?",Integer.class,user);}
    void defaults(JsonNode c){assertEquals(0,c.get("version").asLong());assertEquals(0,c.get("useFields").size());assertEquals(0,c.get("displayFields").size());assertEquals(3,c.size());}
    @Test void defaultDenyReadsDoNotCreateRowsOrEvents()throws Exception{var c=account();defaults(c.get());defaults(c.get());assertEquals(0,rows("user_matching_consents",c.user));assertEquals(0,rows("user_matching_consent_events",c.user));}
    @Test void grantsAreCanonicalAndPersistExactlyOnePrivateEvent()throws Exception{
        var c=account();var saved=data(c.put(0,List.of("PREFERENCES","SKILLS","GOALS","COMMON_TIME"),List.of("GOALS","SKILLS")));
        assertEquals(1,saved.get("version").asLong());assertEquals(List.of("SKILLS","COMMON_TIME","GOALS","PREFERENCES"),json.readValue(saved.get("useFields").toString(),List.class));
        assertEquals(saved,c.get());assertEquals(1,rows("user_matching_consent_events",c.user));
        var audit=json.readTree(db.queryForObject("SELECT selection_json FROM user_matching_consent_events WHERE user_id=?",String.class,c.user));assertEquals(saved,audit);
        assertFalse(saved.toString().contains("email"));assertFalse(saved.toString().contains("availability"));
    }
    @Test void displayWithoutUseAndInconsistentRevocationAreAtomicFailures()throws Exception{
        var c=account();assertEquals(400,c.put(0,List.of(),List.of("SKILLS")).statusCode());assertEquals(0,rows("user_matching_consents",c.user));
        var first=data(c.put(0,List.of("SKILLS"),List.of("SKILLS")));
        assertEquals(400,c.put(1,List.of(),List.of("SKILLS")).statusCode());assertEquals(first,c.get());assertEquals(1,rows("user_matching_consent_events",c.user));
        var off=data(c.put(1,List.of(),List.of()));assertEquals(2,off.get("version").asLong());assertEquals(0,off.get("useFields").size());assertEquals(0,off.get("displayFields").size());
    }
    @Test void independentSwitchesProfileAndSkillsAreNotChanged()throws Exception{
        var c=account();db.update("UPDATE user_profiles SET discoverable=TRUE,team_invitations_enabled=TRUE WHERE user_id=?",c.user);
        var profile=data(c.send("GET","/me",null,false));var matching=data(c.send("GET","/me/matching-profile",null,false));
        data(c.put(0,List.of("COMMON_TIME"),List.of()));data(c.put(1,List.of(),List.of()));
        assertEquals(profile,data(c.send("GET","/me",null,false)));assertEquals(matching,data(c.send("GET","/me/matching-profile",null,false)));
        assertTrue(db.queryForObject("SELECT team_invitations_enabled FROM user_profiles WHERE user_id=?",Boolean.class,c.user));
    }
    @Test void consentDoesNotEnableDiscoverabilityOrInvitations()throws Exception{
        var c=account();data(c.put(0,List.of("SKILLS"),List.of("SKILLS")));
        assertFalse(db.queryForObject("SELECT discoverable FROM user_profiles WHERE user_id=?",Boolean.class,c.user));
        assertFalse(db.queryForObject("SELECT team_invitations_enabled FROM user_profiles WHERE user_id=?",Boolean.class,c.user));
    }
    @Test void staleOrRepeatedVersionCannotDuplicateOrOverwriteChanges()throws Exception{
        var c=account();var first=data(c.put(0,List.of("GOALS"),List.of()));
        assertEquals(409,c.put(0,List.of(),List.of()).statusCode());assertEquals(409,c.put(0,List.of("GOALS"),List.of()).statusCode());
        assertEquals(first,c.get());assertEquals(1,rows("user_matching_consent_events",c.user));
    }
    @Test void evenSameSelectionIsAnExplicitNewVersionWhenCorrectlyConfirmed()throws Exception{
        var c=account();data(c.put(0,List.of(),List.of()));assertEquals(2,data(c.put(1,List.of(),List.of())).get("version").asLong());assertEquals(2,rows("user_matching_consent_events",c.user));
    }
    @Test void otherUserAndAdminCannotSelectSomebodyElseByBodyOrQuery()throws Exception{
        var owner=account();var other=account();db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",other.user);
        assertEquals(200,other.send("POST","/auth/login",Map.of("email",other.email,"password",PASSWORD),true).statusCode());other.token();assertTrue(data(other.send("GET","/me",null,false)).get("roles").toString().contains("ADMIN"));
        var first=data(owner.put(0,List.of("SKILLS"),List.of()));defaults(other.get());
        for(var field:List.of("userId","actorId","role","version")){
            var spoof=new LinkedHashMap<>(body(0,List.of(),List.of()));spoof.put(field,field.equals("role")?"ADMIN":owner.user);
            assertEquals(400,other.send("PUT",PATH,spoof,true).statusCode());
        }
        assertEquals(400,other.send("GET",PATH+"?userId="+owner.user,null,false).statusCode());
        assertEquals(400,other.send("PUT",PATH+"?role=ADMIN",body(0,List.of(),List.of()),true).statusCode());
        assertEquals(first,owner.get());assertEquals(0,rows("user_matching_consents",other.user));
    }
    @Test void requiresSessionCsrfAndRejectsUnknownDuplicateOrMissingFields()throws Exception{
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET",PATH,null,false).statusCode());assertEquals(401,guest.put(0,List.of(),List.of()).statusCode());
        var c=account();assertEquals(403,c.send("PUT",PATH,body(0,List.of(),List.of()),false).statusCode());
        for(var payload:List.of(body(0,List.of("SKILLS","SKILLS"),List.of()),body(0,List.of("SKILLS"),List.of("SKILLS","SKILLS")),body(0,List.of("PRIVATE_EVIDENCE"),List.of()),Map.of("expectedVersion",0,"useFields",List.of()),body(-1,List.of(),List.of())))
            assertEquals(400,c.send("PUT",PATH,payload,true).statusCode());
        assertEquals(0,rows("user_matching_consents",c.user));
    }
    @Test void nullAndOversizedListsOrFractionalVersionAreRejected()throws Exception{
        var c=account();var nulls=new LinkedHashMap<>(body(0,List.of(),List.of()));nulls.put("useFields",null);
        assertEquals(400,c.send("PUT",PATH,nulls,true).statusCode());
        var array=new ArrayList<String>();array.add(null);var payload=new LinkedHashMap<>(body(0,List.of(),List.of()));payload.put("displayFields",array);assertEquals(400,c.send("PUT",PATH,payload,true).statusCode());
        assertEquals(400,c.put(0,Collections.nCopies(5,"SKILLS"),List.of()).statusCode());payload=new LinkedHashMap<>(body(0,List.of(),List.of()));payload.put("expectedVersion",.5);assertEquals(400,c.send("PUT",PATH,payload,true).statusCode());
    }
    @Test void teenCannotGrantButMayRevokeExistingConsent()throws Exception{
        var c=account();data(c.put(0,List.of("SKILLS"),List.of("SKILLS")));db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);
        assertEquals(403,c.put(1,List.of("GOALS"),List.of()).statusCode());assertEquals(1,c.get().get("version").asLong());
        var off=data(c.put(1,List.of(),List.of()));assertEquals(0,off.get("displayFields").size());assertEquals(2,off.get("version").asLong());
    }
    @Test void versionExhaustionDoesNotOverflow()throws Exception{
        var c=account();data(c.put(0,List.of(),List.of()));db.update("UPDATE user_matching_consents SET version=? WHERE user_id=?",Long.MAX_VALUE,c.user);
        assertEquals(409,c.put(Long.MAX_VALUE,List.of(),List.of()).statusCode());assertEquals(Long.MAX_VALUE,c.get().get("version").asLong());assertEquals(1,rows("user_matching_consent_events",c.user));
    }
    @Test void concurrentFirstWritesHaveOneWinnerAndOneAudit()throws Exception{var c=account();race(c,0);assertEquals(1,rows("user_matching_consents",c.user));assertEquals(1,rows("user_matching_consent_events",c.user));}
    @Test void concurrentUpdatesHaveOneWinnerAndOneNewAudit()throws Exception{var c=account();data(c.put(0,List.of(),List.of()));race(c,1);assertEquals(2,rows("user_matching_consent_events",c.user));assertEquals(2,c.get().get("version").asLong());}
    void race(Client c,long version)throws Exception{
        var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var tasks=List.of(pool.submit(()->{start.await();return c.put(version,List.of("SKILLS"),List.of()).statusCode();}),pool.submit(()->{start.await();return c.put(version,List.of("GOALS"),List.of()).statusCode();}));start.countDown();var codes=new ArrayList<Integer>();for(var task:tasks)codes.add(task.get(15,TimeUnit.SECONDS));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
    }
    void auditCollision(Client c,long version){db.update("INSERT INTO user_matching_consent_events(user_id,version,selection_json,created_at) VALUES(?,?,JSON_OBJECT('syntheticFailure',TRUE),UTC_TIMESTAMP(6))",c.user,version);}
    @Test void auditInsertFailureRollsBackFirstConsentAndSameVersionCanRetry()throws Exception{
        var c=account();auditCollision(c,1);assertEquals(500,c.put(0,List.of("SKILLS"),List.of()).statusCode());assertEquals(0,rows("user_matching_consents",c.user));assertEquals(1,rows("user_matching_consent_events",c.user));
        db.update("DELETE FROM user_matching_consent_events WHERE user_id=?",c.user);assertEquals(1,data(c.put(0,List.of("GOALS"),List.of())).get("version").asLong());
    }
    @Test void auditFailureAlsoRollsBackAnExistingConsentUpdate()throws Exception{
        var c=account();var first=data(c.put(0,List.of("SKILLS"),List.of()));auditCollision(c,2);assertEquals(500,c.put(1,List.of(),List.of()).statusCode());assertEquals(first,c.get());
        db.update("DELETE FROM user_matching_consent_events WHERE user_id=? AND version=2",c.user);assertEquals(2,data(c.put(1,List.of(),List.of())).get("version").asLong());
    }
    @Test void databaseRejectsDisplayWithoutUseAndInvalidBooleanOrVersion()throws Exception{
        var c=account();data(c.put(0,List.of(),List.of()));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_matching_consents SET display_skills=1 WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_matching_consents SET use_goals=2 WHERE user_id=?",c.user));
        assertThrows(DataAccessException.class,()->db.update("UPDATE user_matching_consents SET version=0 WHERE user_id=?",c.user));
        assertEquals(1,c.get().get("version").asLong());
    }
    @Test void logoutAndDisabledAccountCannotReadOrChangeConsent()throws Exception{
        var c=account();assertEquals(204,c.send("POST","/auth/logout",null,true).statusCode());assertEquals(401,c.send("GET",PATH,null,false).statusCode());
        var disabled=account();db.update("UPDATE users SET status='DISABLED' WHERE id=?",disabled.user);assertEquals(401,disabled.send("GET",PATH,null,false).statusCode());assertEquals(0,rows("user_matching_consents",disabled.user));
    }
    @Test void readsAndWritesAreNotCacheableAndExposeNoOtherProfileFields()throws Exception{
        var c=account();var get=c.send("GET",PATH,null,false);assertTrue(get.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        var put=c.put(0,List.of("COMMON_TIME"),List.of("COMMON_TIME"));assertTrue(put.headers().firstValue("Cache-Control").orElse("").contains("no-store"));assertEquals(3,data(put).size());
        assertEquals(400,c.send("GET",PATH+"?x=1&x=2",null,false).statusCode());
    }
    @Test void teenMayExplicitlyCloseEvenWithoutPreviousGrant()throws Exception{
        var c=account();db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);
        defaults(c.get());var off=data(c.put(0,List.of(),List.of()));assertEquals(1,off.get("version").asLong());
        assertEquals(403,c.put(1,List.of("COMMON_TIME"),List.of()).statusCode());assertEquals(off,c.get());assertEquals(1,rows("user_matching_consent_events",c.user));
    }
    @Test void selectionAndAuditUseOneServerTimestampAndRejectClientTimestamp()throws Exception{
        var c=account();data(c.put(0,List.of("SKILLS"),List.of()));
        assertEquals(db.queryForObject("SELECT updated_at FROM user_matching_consents WHERE user_id=?",java.sql.Timestamp.class,c.user),db.queryForObject("SELECT created_at FROM user_matching_consent_events WHERE user_id=?",java.sql.Timestamp.class,c.user));
        var spoof=new LinkedHashMap<>(body(1,List.of(),List.of()));spoof.put("updatedAt","2000-01-01T00:00:00Z");
        assertEquals(400,c.send("PUT",PATH,spoof,true).statusCode());assertEquals(1,c.get().get("version").asLong());assertEquals(1,rows("user_matching_consent_events",c.user));
    }
    @Test void eachFieldCanBeGrantedDisplayedAndRevokedIndependently()throws Exception{
        var c=account();long version=0;
        for(String field:List.of("SKILLS","COMMON_TIME","GOALS","PREFERENCES")){
            var saved=data(c.put(version++,List.of(field),List.of(field)));
            assertEquals(field,saved.get("useFields").get(0).asText());assertEquals(1,saved.get("useFields").size());assertEquals(saved.get("useFields"),saved.get("displayFields"));assertEquals(saved,c.get());
            var off=data(c.put(version++,List.of(),List.of()));assertEquals(0,off.get("useFields").size());assertEquals(0,off.get("displayFields").size());
        }
        assertEquals(8,rows("user_matching_consent_events",c.user));
    }
}