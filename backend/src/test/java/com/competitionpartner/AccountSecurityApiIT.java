package com.competitionpartner;

import java.net.*;
import java.net.http.*;
import java.sql.Connection;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP + independent cookie jars + MySQL; clock only replaces elapsed-time waiting. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000",
    "app.auth-rate-limit.logins-per-minute=1000",
    "app.auth-rate-limit.security-actions-per-minute=1000",
    "app.session.max-age=PT1H"})
@Import(AccountSecurityApiIT.TestClockConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AccountSecurityApiIT {
    private static final String PASSWORD="Security-original-passphrase-42";
    private static final String NEW_PASSWORD="Security-changed-passphrase-73";
    private static final Instant START=Instant.parse("2026-11-04T00:00:00Z");
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PasswordEncoder encoder;
    @Autowired MutableClock clock;
    private final ObjectMapper json=new ObjectMapper();
    private final Set<String> createdEmails=ConcurrentHashMap.newKeySet();

    @TestConfiguration(proxyBeanMethods=false)
    static class TestClockConfiguration {
        @Bean @Primary TestMail recoveryMail(){return new TestMail();}
        @Bean @Primary MutableClock accountSecurityClock() { return new MutableClock(); }
    }
    static class MutableClock extends Clock {
        private final AtomicReference<Instant> now=new AtomicReference<>(START);
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(),zone); }
        @Override public Instant instant() { return now.get(); }
        void reset() { now.set(START); }
        void advance(Duration duration) { now.updateAndGet(value -> value.plus(duration)); }
    }

    @BeforeAll void requireDedicatedRealMySql() throws Exception {
        assertEquals("competition_partner_test",jdbc.queryForObject("SELECT DATABASE()",String.class));
        try (Connection connection=dataSource.getConnection()) {
            assertEquals("MySQL",connection.getMetaData().getDatabaseProductName());
        }
    }
    @BeforeEach void resetClock() { clock.reset();testMail.active=false;testMail.codes.clear(); }
    @AfterEach void cleanOnlyAccountsCreatedByThisTest() {
        for (String email:createdEmails) {
            jdbc.update("DELETE a FROM account_status_actions a JOIN users u ON u.id=a.user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE r FROM account_change_requests r JOIN users u ON u.id=r.user_id WHERE u.email_normalized=?",email);
        }
        for (String email:createdEmails) {
            jdbc.update("DELETE r FROM user_roles r JOIN users u ON u.id=r.user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE p FROM user_profiles p JOIN users u ON u.id=p.user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE FROM users WHERE email_normalized=?",email);
        }
        createdEmails.clear();
    }

    private final class Browser {
        final CookieManager cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);
        final HttpClient client=HttpClient.newBuilder().cookieHandler(cookies)
            .connectTimeout(Duration.ofSeconds(5)).build();
        String csrf;
        String email;
        long userId;
        HttpResponse<String> send(String method,String path,Object body,boolean withCsrf) throws Exception {
            var request=HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(20));
            if (withCsrf && csrf!=null) request.header("X-CSRF-TOKEN",csrf);
            if (body!=null) request.header("Content-Type","application/json");
            request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            return client.send(request.build(),HttpResponse.BodyHandlers.ofString());
        }
        void refreshCsrf() throws Exception {
            var response=send("GET","/auth/csrf",null,false);
            assertEquals(200,response.statusCode(),response.body());
            csrf=data(response).get("token").asText();
        }
        HttpResponse<String> attemptLogin(String address,String password) throws Exception {
            refreshCsrf();
            var response=send("POST","/auth/login",Map.of("email",address,"password",password),true);
            if (response.statusCode()==200) {
                email=address;
                userId=Long.parseLong(data(response).get("id").asText());
                refreshCsrf();
            }
            return response;
        }
        String sessionCookie() {
            return cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("CP_SESSION") && !cookie.hasExpired())
                .findFirst().orElseThrow().getValue();
        }
    }
    private URI uri(String path) { return URI.create("http://127.0.0.1:"+port+"/api/v1"+path); }
    private JsonNode data(HttpResponse<String> response) { return json.readTree(response.body()).get("data"); }
    private Browser account() throws Exception {
        var browser=new Browser();
        String email="security-"+UUID.randomUUID()+"@example.invalid";
        createdEmails.add(email);
        browser.refreshCsrf();
        var registered=browser.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,
            "nickname","账号安全接口测试者","ageBand","ADULT"),true);
        assertEquals(201,registered.statusCode(),registered.body());
        assertEquals(200,browser.attemptLogin(email,PASSWORD).statusCode());
        return browser;
    }
    private Browser login(String email,String password) throws Exception {
        var browser=new Browser();
        var response=browser.attemptLogin(email,password);
        assertEquals(200,response.statusCode(),response.body());
        return browser;
    }
    private Map<String,Object> change(String current,String next) {
        var body=new LinkedHashMap<String,Object>();
        body.put("currentPassword",current); body.put("newPassword",next); return body;
    }
    private record CredentialState(long version,String passwordHash,String status) {
        @Override public String toString() { return "CredentialState[version="+version+", passwordHash=hidden, status="+status+"]"; }
    }
    private CredentialState state(long userId) {
        return jdbc.queryForObject("SELECT security_version,password_hash,status FROM users WHERE id=?",
            (result,row) -> new CredentialState(result.getLong(1),result.getString(2),result.getString(3)),userId);
    }
    private void assertRejectedWithoutChange(Browser browser,String path,Map<String,Object> body,int status,String code) throws Exception {
        var before=state(browser.userId);
        var response=browser.send("POST",path,body,true);
        assertEquals(status,response.statusCode(),response.body());
        if (code!=null) assertEquals(code,json.readTree(response.body()).get("code").asText());
        assertEquals(before,state(browser.userId));
        assertEquals(200,browser.send("GET","/me/security",null,false).statusCode(),"Rejected operation must not revoke the valid session");
    }
    private int replayCookie(String cookie,String path) throws Exception {
        var request=HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10))
            .header("Cookie","CP_SESSION="+cookie).GET().build();
        return HttpClient.newHttpClient().send(request,HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    @Test void sessionInfoContainsOnlyServerTimesAndNoCredentials() throws Exception {
        var browser=account();
        var response=browser.send("GET","/me/security",null,false);
        assertEquals(200,response.statusCode(),response.body());
        var info=data(response);
        assertEquals(2,info.size());
        assertEquals(START,Instant.parse(info.get("sessionStartedAt").asText()));
        assertEquals(START.plus(Duration.ofHours(1)),Instant.parse(info.get("absoluteExpiresAt").asText()));
        assertFalse(response.body().contains(PASSWORD));
        assertFalse(response.body().contains("passwordHash"));
        assertFalse(response.body().contains("securityVersion"));
        assertEquals("no-store",response.headers().firstValue("cache-control").orElseThrow());
    }

    @Test void passwordChangeRevokesBothSessionsAndOldCookieReplays() throws Exception {
        var first=account(); var second=login(first.email,PASSWORD);
        String firstCookie=first.sessionCookie(),secondCookie=second.sessionCookie();
        var response=first.send("POST","/me/password",change(PASSWORD,NEW_PASSWORD),true);
        assertEquals(204,response.statusCode(),response.body()); assertTrue(response.body().isEmpty());
        assertTrue(response.headers().allValues("set-cookie").stream().flatMap(value -> java.net.HttpCookie.parse(value).stream())
                .anyMatch(cookie -> cookie.getName().equals("CP_SESSION") && cookie.getValue().isEmpty() && cookie.hasExpired()),
            () -> response.headers().allValues("set-cookie").stream().map(value -> value.replaceAll("CP_SESSION=[^;]*","CP_SESSION=<redacted>")).toList().toString());
        assertTrue(first.cookies.getCookieStore().getCookies().stream().noneMatch(cookie -> cookie.getName().equals("CP_SESSION") && !cookie.hasExpired()));
        assertEquals(401,first.send("GET","/me",null,false).statusCode());
        assertEquals(401,second.send("GET","/me/security",null,false).statusCode());
        assertEquals(401,replayCookie(firstCookie,"/me/matching-profile"));
        assertEquals(401,replayCookie(secondCookie,"/profile-options"));
        var state=state(first.userId);
        assertEquals(1,state.version()); assertTrue(encoder.matches(NEW_PASSWORD,state.passwordHash()));
        assertFalse(encoder.matches(PASSWORD,state.passwordHash()));
        assertEquals(401,new Browser().attemptLogin(first.email,PASSWORD).statusCode());
        assertEquals(first.userId,login(first.email,NEW_PASSWORD).userId);
    }

    @Test void revokeAllSessionsPreservesPasswordAndOtherUsersSessions() throws Exception {
        var alice=account(); var aliceOther=login(alice.email,PASSWORD); var bob=account();
        var before=state(alice.userId); var bobBefore=state(bob.userId);
        String cookie=aliceOther.sessionCookie();
        var response=alice.send("POST","/me/sessions/revoke",Map.of("currentPassword",PASSWORD),true);
        assertEquals(204,response.statusCode(),response.body());
        assertEquals(401,alice.send("GET","/me",null,false).statusCode());
        assertEquals(401,aliceOther.send("GET","/profile-options",null,false).statusCode());
        assertEquals(401,replayCookie(cookie,"/me/security"));
        var after=state(alice.userId);
        assertEquals(before.version()+1,after.version());
        assertTrue(before.passwordHash().equals(after.passwordHash()),"Revocation must preserve the credential hash");
        assertEquals(bobBefore,state(bob.userId));
        assertEquals(200,bob.send("GET","/me/security",null,false).statusCode());
        assertEquals(alice.userId,login(alice.email,PASSWORD).userId);
    }

    @Test void wrongCurrentPasswordDoesNotChangeCredentialsOrRevokeSessions() throws Exception {
        var browser=account();
        assertRejectedWithoutChange(browser,"/me/password",change("Wrong-current-passphrase",NEW_PASSWORD),400,"CURRENT_PASSWORD_INVALID");
        assertRejectedWithoutChange(browser,"/me/sessions/revoke",Map.of("currentPassword","Wrong-current-passphrase"),400,"CURRENT_PASSWORD_INVALID");
        assertRejectedWithoutChange(browser,"/me/password",change("密".repeat(25),NEW_PASSWORD),400,"CURRENT_PASSWORD_INVALID");
    }

    @Test void sameWeakAndOversizePasswordsAreRejectedWithoutSideEffects() throws Exception {
        var browser=account();
        assertRejectedWithoutChange(browser,"/me/password",change(PASSWORD,PASSWORD),400,"SAME_PASSWORD");
        for (String next:List.of("short","密".repeat(25),"a".repeat(73)))
            assertRejectedWithoutChange(browser,"/me/password",change(PASSWORD,next),400,null);
    }

    @Test void utf8PasswordAt72ByteBoundaryCanBeChangedAndUsedForLogin() throws Exception {
        var browser=account(); String next="密".repeat(24);
        assertEquals(204,browser.send("POST","/me/password",change(PASSWORD,next),true).statusCode());
        assertEquals(browser.userId,login(browser.email,next).userId);
        assertTrue(encoder.matches(next,state(browser.userId).passwordHash()));
    }

    @Test void clientCannotChooseTargetUserSecurityVersionOrRoles() throws Exception {
        var alice=account(); var bob=account(); var bobBefore=state(bob.userId);
        for (String field:List.of("userId","securityVersion","roles")) {
            var request=change(PASSWORD,NEW_PASSWORD);
            request.put(field,field.equals("roles")?List.of("ADMIN"):Long.toString(bob.userId));
            assertRejectedWithoutChange(alice,"/me/password",request,400,"INVALID_REQUEST");
        }
        var revoke=new LinkedHashMap<String,Object>(); revoke.put("currentPassword",PASSWORD); revoke.put("userId",bob.userId);
        assertRejectedWithoutChange(alice,"/me/sessions/revoke",revoke,400,"INVALID_REQUEST");
        assertEquals(404,alice.send("POST","/users/"+bob.userId+"/password",change(PASSWORD,NEW_PASSWORD),true).statusCode());
        assertEquals(bobBefore,state(bob.userId));
        assertEquals(200,bob.send("GET","/me/security",null,false).statusCode());
    }

    @Test void requiredPasswordFieldsAndUnknownFieldsAreValidated() throws Exception {
        var browser=account();
        for (String field:List.of("currentPassword","newPassword")) {
            var missing=change(PASSWORD,NEW_PASSWORD); missing.remove(field);
            assertRejectedWithoutChange(browser,"/me/password",missing,400,null);
            var empty=change(PASSWORD,NEW_PASSWORD); empty.put(field,"");
            assertRejectedWithoutChange(browser,"/me/password",empty,400,null);
            var absent=change(PASSWORD,NEW_PASSWORD); absent.put(field,null);
            assertRejectedWithoutChange(browser,"/me/password",absent,400,null);
        }
        assertRejectedWithoutChange(browser,"/me/sessions/revoke",new LinkedHashMap<>(),400,null);
    }

    @Test void authenticationAndCsrfAreRequiredForSensitiveOperations() throws Exception {
        var guest=new Browser();
        assertEquals(401,guest.send("GET","/me/security",null,false).statusCode());
        assertEquals(403,guest.send("POST","/me/password",change(PASSWORD,NEW_PASSWORD),false).statusCode());
        guest.refreshCsrf();
        assertEquals(401,guest.send("POST","/me/password",change(PASSWORD,NEW_PASSWORD),true).statusCode());
        var browser=account(); var before=state(browser.userId);
        assertEquals(403,browser.send("POST","/me/password",change(PASSWORD,NEW_PASSWORD),false).statusCode());
        assertEquals(403,browser.send("POST","/me/sessions/revoke",Map.of("currentPassword",PASSWORD),false).statusCode());
        assertEquals(before,state(browser.userId));
        assertEquals(200,browser.send("GET","/me/security",null,false).statusCode());
    }

    @Test void disabledAccountCannotReachAnyProtectedDictionaryOrSecurityRoute() throws Exception {
        var browser=account(); var other=login(browser.email,PASSWORD); var third=login(browser.email,PASSWORD);
        jdbc.update("UPDATE users SET status='DISABLED' WHERE id=?",browser.userId);
        assertEquals(401,browser.send("GET","/profile-options",null,false).statusCode());
        assertEquals(401,other.send("GET","/me/security",null,false).statusCode());
        assertEquals(401,third.send("POST","/me/password",change(PASSWORD,NEW_PASSWORD),true).statusCode());
        assertEquals(0,state(browser.userId).version());
        assertEquals(401,new Browser().attemptLogin(browser.email,PASSWORD).statusCode());
    }

    @Test void roleRemovalInvalidatesTheOldPrivilegedSessionBeforeAuthorization() throws Exception {
        var browser=account();
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",browser.userId);
        var admin=login(browser.email,PASSWORD);
        assertEquals(404,admin.send("GET","/admin/session-security-probe",null,false).statusCode(),"No admin business endpoint is implemented; the fixture checks the authorization boundary only");
        jdbc.update("DELETE FROM user_roles WHERE user_id=? AND role='ADMIN'",browser.userId);
        assertEquals(401,admin.send("GET","/admin/session-security-probe",null,false).statusCode());
        var ordinary=login(browser.email,PASSWORD);
        assertEquals(403,ordinary.send("GET","/admin/session-security-probe",null,false).statusCode());
    }

    @Test void grantingPrivilegeAlsoRequiresARefreshedLogin() throws Exception {
        var browser=account();
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",browser.userId);
        assertEquals(401,browser.send("GET","/me/security",null,false).statusCode());
        var renewed=login(browser.email,PASSWORD);
        assertEquals(404,renewed.send("GET","/admin/session-security-probe",null,false).statusCode());
    }

    @Test void absoluteDeadlineExpiresEvenWhenTheSessionWasRecentlyUsed() throws Exception {
        var browser=account(); String cookie=browser.sessionCookie();
        clock.advance(Duration.ofMinutes(50));
        assertEquals(200,browser.send("GET","/me",null,false).statusCode());
        browser.refreshCsrf();
        var info=data(browser.send("GET","/me/security",null,false));
        assertEquals(START.plus(Duration.ofHours(1)),Instant.parse(info.get("absoluteExpiresAt").asText()),"Reads and CSRF refresh must not extend the absolute deadline");
        clock.advance(Duration.ofMinutes(10));
        var expired=browser.send("GET","/me/security",null,false);
        assertEquals(401,expired.statusCode(),expired.body());
        assertEquals("SESSION_EXPIRED",json.readTree(expired.body()).get("code").asText());
        assertEquals(401,replayCookie(cookie,"/me"));
        assertEquals(200,browser.attemptLogin(browser.email,PASSWORD).statusCode());
        assertEquals(START.plus(Duration.ofHours(1)),Instant.parse(data(browser.send("GET","/me/security",null,false)).get("sessionStartedAt").asText()));
    }

    @Test void successfulLoginStartsItsOwnDeadlineRatherThanTheAnonymousSessionTime() throws Exception {
        var browser=account();
        assertEquals(204,browser.send("POST","/auth/logout",null,true).statusCode());
        browser.refreshCsrf();
        clock.advance(Duration.ofHours(2));
        assertEquals(200,browser.attemptLogin(browser.email,PASSWORD).statusCode());
        var info=data(browser.send("GET","/me/security",null,false));
        assertEquals(START.plus(Duration.ofHours(2)),Instant.parse(info.get("sessionStartedAt").asText()));
        assertEquals(START.plus(Duration.ofHours(3)),Instant.parse(info.get("absoluteExpiresAt").asText()));
    }

    @Test void publicLoginCanReplaceAStaleSecurityVersionWithoutUsingTheOldIdentity() throws Exception {
        var browser=account(); String oldCookie=browser.sessionCookie();
        jdbc.update("UPDATE users SET security_version=security_version+1 WHERE id=?",browser.userId);
        assertEquals(200,browser.attemptLogin(browser.email,PASSWORD).statusCode());
        assertEquals(200,browser.send("GET","/me/security",null,false).statusCode());
        assertEquals(401,replayCookie(oldCookie,"/me"));
    }

    @Test void concurrentPasswordChangesHaveOnlyOneCommittedWinner() throws Exception {
        var first=account(); var second=login(first.email,PASSWORD);
        String alternative="Security-alternative-passphrase-19";
        var barrier=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var a=workers.submit(() -> { barrier.await(); return first.send("POST","/me/password",change(PASSWORD,NEW_PASSWORD),true); });
            var b=workers.submit(() -> { barrier.await(); return second.send("POST","/me/password",change(PASSWORD,alternative),true); });
            var left=a.get(30,TimeUnit.SECONDS); var right=b.get(30,TimeUnit.SECONDS);
            assertEquals(1,(left.statusCode()==204?1:0)+(right.statusCode()==204?1:0));
            int rejected=left.statusCode()==204?right.statusCode():left.statusCode();
            assertTrue(rejected==401 || rejected==409,"Concurrent stale operation must fail with authentication/state conflict, got "+rejected);
            String winner=left.statusCode()==204?NEW_PASSWORD:alternative;
            String loser=left.statusCode()==204?alternative:NEW_PASSWORD;
            assertEquals(1,state(first.userId).version());
            assertTrue(encoder.matches(winner,state(first.userId).passwordHash()));
            assertEquals(401,new Browser().attemptLogin(first.email,loser).statusCode());
            assertEquals(401,new Browser().attemptLogin(first.email,PASSWORD).statusCode());
            assertEquals(first.userId,login(first.email,winner).userId);
            assertEquals(401,first.send("GET","/me",null,false).statusCode());
            assertEquals(401,second.send("GET","/me",null,false).statusCode());
        } finally { workers.shutdownNow(); }
    }

    @Test void passwordChangeAndRevokeShareTheSameSecurityVersionGuard() throws Exception {
        var first=account(); var second=login(first.email,PASSWORD);
        var barrier=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var change=workers.submit(() -> { barrier.await(); return first.send("POST","/me/password",change(PASSWORD,NEW_PASSWORD),true); });
            var revoke=workers.submit(() -> { barrier.await(); return second.send("POST","/me/sessions/revoke",Map.of("currentPassword",PASSWORD),true); });
            var changed=change.get(30,TimeUnit.SECONDS); var revoked=revoke.get(30,TimeUnit.SECONDS);
            assertEquals(1,(changed.statusCode()==204?1:0)+(revoked.statusCode()==204?1:0));
            int rejected=changed.statusCode()==204?revoked.statusCode():changed.statusCode();
            assertTrue(rejected==401 || rejected==409);
            var state=state(first.userId);
            assertEquals(1,state.version());
            assertTrue(encoder.matches(changed.statusCode()==204?NEW_PASSWORD:PASSWORD,state.passwordHash()));
        } finally { workers.shutdownNow(); }
    }

    @Test void databaseRejectsNegativeSecurityVersions() throws Exception {
        var browser=account(); var before=state(browser.userId);
        assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE users SET security_version=-1 WHERE id=?",browser.userId));
        assertEquals(before,state(browser.userId));
    }
    private static class TestMail implements com.competitionpartner.modules.auth.service.RecoveryMail {
        volatile boolean active;
        final BlockingQueue<String> codes=new LinkedBlockingQueue<>();
        public boolean enabled(){return active;}
        public boolean deliver(String address,String code,boolean verify){
            if(!active || !address.endsWith("@example.invalid"))return false;
            codes.add(code);return true;
        }
    }
    @Autowired TestMail testMail;
    private Map<String,Object> proof(){return Map.of("currentPassword",PASSWORD,"confirmed",true);}
    private String generate(Browser user)throws Exception {
        var response=user.send("POST","/me/recovery/code",proof(),true);
        assertEquals(200,response.statusCode());
        assertTrue(response.headers().firstValue("cache-control").orElse("").contains("no-store"));
        String code=data(response).get("code").asText();
        assertEquals(48,code.length());
        return code;
    }
    private Map<String,Object> resetBody(Browser user,String code,String method){
        return Map.of("email", user.email,"newPassword",NEW_PASSWORD,"method",method,"code",code);
    }
    private Browser guest()throws Exception{var b=new Browser();b.refreshCsrf();return b;}

    @Test void changeAndRecoveryAcceptSixCharactersAndRejectFiveWithoutConsumingCode() throws Exception {
        var user = account();
        String email = user.email;
        String changed = "!@#$%^";
        assertEquals(204, user.send("POST", "/me/password", change(PASSWORD, changed), true).statusCode());
        assertEquals(401, new Browser().attemptLogin(email, PASSWORD).statusCode());
        var current = login(email, changed);
        var issued = current.send("POST", "/me/recovery/code",
            Map.of("currentPassword", changed, "confirmed", true), true);
        assertEquals(200, issued.statusCode());
        var reset = new HashMap<>(resetBody(current, data(issued).get("code").asText(), "OFFLINE"));
        var guest = guest();
        var path = "/auth/recovery/reset";
        reset.put("newPassword", "12345");
        assertEquals(400, guest.send("POST", path, reset, true).statusCode());
        assertEquals(200, current.send("GET", "/me/security", null, false).statusCode());
        reset.put("newPassword", "834705");
        assertEquals(204, guest.send("POST", path, reset, true).statusCode());
        assertEquals(401, current.send("GET", "/me/security", null, false).statusCode());
        assertEquals(401, new Browser().attemptLogin(email, changed).statusCode());
        assertEquals(user.userId, login(email, "834705").userId);
    }

    @Test void offlineCodeIsPrivateRotatedSingleUseAndInvalidatesOtherCookies() throws Exception{
        var user=account();
        var other=login(user.email,PASSWORD);
        var a=guest();var b=guest();
        var path="/auth/recovery/reset";
        assertEquals(401,a.send("POST","/me/recovery/code",proof(),true).statusCode());
        assertEquals(403,user.send("POST","/me/recovery/code",proof(),false).statusCode());
        assertEquals(400,user.send("POST","/me/recovery/code",Map.of("currentPassword",NEW_PASSWORD,"confirmed",true),true).statusCode());
        String old=generate(user),code=generate(user);
        var view=user.send("GET","/me/recovery",null,false);
        assertFalse(view.body().contains(code));assertFalse(view.body().contains("digest"));
        assertEquals(400,a.send("POST",path,resetBody(user,old,"OFFLINE"),true).statusCode());
        var input=resetBody(user,code,"OFFLINE");
        assertEquals(403,a.send("POST",path,input,false).statusCode());
        var pool=Executors.newFixedThreadPool(2);
        try {
            var f=pool.submit(()->a.send("POST",path,input,true).statusCode());
            var g=pool.submit(()->b.send("POST",path,input,true).statusCode());
            var codes=new ArrayList<>(List.of(f.get(20,TimeUnit.SECONDS),g.get(20,TimeUnit.SECONDS)));
            Collections.sort(codes);assertEquals(List.of(204,400),codes);
        } finally {pool.shutdownNow();}
        for(var session:List.of(user,other))
            assertEquals(401,session.send("GET","/me/security",null,false).statusCode());
        assertEquals(400,guest().send("POST",path,input,true).statusCode());
        assertEquals(401,guest().attemptLogin(user.email,PASSWORD).statusCode());
        login(user.email,NEW_PASSWORD);
    }

    @Test void recoveryFailsClosedForMissingMailExpiredOrRevokedCode()throws Exception{
        var user=account();var guest=guest();
        assertFalse(data(guest.send("GET","/auth/recovery",null,false)).get("emailAvailable").asBoolean());
        assertEquals(503,guest.send("POST","/auth/recovery/email",Map.of("email",user.email),true).statusCode());
        var body=resetBody(user,generate(user),"OFFLINE");
        assertEquals(204,user.send("POST","/me/sessions/revoke",Map.of("currentPassword",PASSWORD),true).statusCode());
        assertEquals(400,guest.send("POST","/auth/recovery/reset",body,true).statusCode());
        var next=login(user.email,PASSWORD);
        var expired=resetBody(next,generate(next),"OFFLINE");
        clock.advance(Duration.ofDays(365));
        assertEquals(400,guest().send("POST","/auth/recovery/reset",expired,true).statusCode());
        login(user.email,PASSWORD);
    }
    @Test void mailUsesVerifiedAddressPurposeAndExpiryWithoutDisclosingAddressExistence()throws Exception{
        testMail.active=true;
        var user=account();var guest=guest();
        String request="/auth/recovery/email",reset="/auth/recovery/reset",verify="/me/recovery/verify";
        var absent=guest.send("POST",request,Map.of("email","no-user@example.invalid"),true);
        assertEquals(202,absent.statusCode());
        assertEquals(204,user.send("POST","/me/recovery/email",proof(),true).statusCode());
        var first=testMail.codes.poll(4,TimeUnit.SECONDS);assertNotNull(first);
        assertEquals(400,guest.send("POST",reset,resetBody(user,first,"RESET"),true).statusCode());
        clock.advance(Duration.ofMinutes(10));
        assertEquals(400,user.send("POST",verify,Map.of("code",first),true).statusCode());
        assertEquals(204,user.send("POST","/me/recovery/email",proof(),true).statusCode());
        var fresh=testMail.codes.remove();
        assertEquals(204,user.send("POST",verify,Map.of("code",fresh),true).statusCode());
        assertEquals(400,user.send("POST",verify,Map.of("code",fresh),true).statusCode());
        assertTrue(data(user.send("GET","/me/recovery",null,false)).get("verified").asBoolean());
        var ok=guest.send("POST",request,Map.of("email",user.email),true);
        assertEquals(absent.statusCode(),ok.statusCode());assertEquals(absent.body(),ok.body());
        var code=testMail.codes.poll(5,TimeUnit.SECONDS);assertNotNull(code);
        assertEquals(400,guest.send("POST",reset,resetBody(user,code,"OFFLINE"),true).statusCode());
        assertEquals(204,guest.send("POST",reset,resetBody(user,code,"RESET"),true).statusCode());
        assertEquals(400,guest().send("POST",reset,resetBody(user,code,"RESET"),true).statusCode());
        login(user.email,NEW_PASSWORD);
    }

    @Test void adminCanFindAndRestoreAnOlderDeactivationWithoutChangingTheGlobalLimit() throws Exception {
        var owner = account();
        var other = account();
        var reviewer = account();
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')", reviewer.userId);
        var admin = login(reviewer.email, PASSWORD);
        String requests = "/admin/account-requests";
        String actions = "/admin/account-actions";
        String filter = "?userId=" + owner.userId;
        var apply = new LinkedHashMap<>(proof());
        apply.put("changeType", "DEACTIVATE");
        var id = data(owner.send("POST", "/me/account-requests", apply, true)).get("requestId").asText();
        assertEquals(201, other.send("POST", "/me/account-requests", apply, true).statusCode());
        for (String endpoint : List.of(requests, actions)) {
            assertEquals(403, other.send("GET", endpoint + filter, null, false).statusCode());
            for (String invalid : List.of("", "0", "01", "abc", "9223372036854775808")) {
                assertEquals(400, admin.send("GET", endpoint + "?userId=" + invalid, null, false).statusCode());
            }
        }
        var inbox = data(admin.send("GET", requests + filter, null, false));
        assertEquals(1, inbox.size());
        assertEquals(id, inbox.get(0).get("requestId").asText());
        var decision = Map.of("accept", true, "confirmed", true, "explanation", "合成数据停用核对");
        assertEquals(204, admin.send("POST", requests + "/" + id + "/decision", decision, true).statusCode());
        assertEquals(0, data(admin.send("GET", requests + filter, null, false)).size());

        // 仅在独立测试库中构造其他账号的 25 组历史停用和恢复，让目标记录排在第 51 条。
        var history = account();
        for (int i = 0; i < 25; i++) {
            String request = UUID.randomUUID().toString();
            jdbc.update("""
                    INSERT INTO account_change_requests(request_id,user_id,change_type,security_version,
                        state,created_at,handled_at,handler_id,explanation)
                    VALUES (?,?,'DEACTIVATE',?,'ACCEPTED',NOW(6),NOW(6),?,'合成历史')
                    """, request, history.userId, 2 * i, admin.userId);
            jdbc.update("""
                    INSERT INTO account_status_actions(user_id,actor_id,previous_status,new_status,reason,request_id,created_at)
                    VALUES (?,?,'ACTIVE','DISABLED','合成停用',?,NOW(6)),(?,?,'DISABLED','ACTIVE','合成恢复',?,NOW(6))
                    """, history.userId, admin.userId, request, history.userId, admin.userId, request);
        }
        var recent = data(admin.send("GET", actions, null, false));
        assertEquals(50, recent.size());
        for (var row : recent) assertEquals(Long.toString(history.userId), row.get("userId").asText());
        var specific = data(admin.send("GET", actions + filter, null, false));
        assertEquals(1, specific.size());
        assertEquals(id, specific.get(0).get("requestId").asText());
        assertEquals("DISABLED", specific.get(0).get("newStatus").asText());
        String restore = requests + "/" + id + "/restore";
        assertEquals(204, admin.send("POST", restore, decision, true).statusCode());
        assertEquals(409, admin.send("POST", restore, decision, true).statusCode());
        assertEquals("ACTIVE", data(admin.send("GET", actions + filter, null, false)).get(0).get("newStatus").asText());
        assertEquals(1, data(admin.send("GET", requests + "?userId=" + other.userId, null, false)).size());
    }

    @Test void lifecycleIsOwnerRequestedIndependentlyProcessedAndKeepsProfile()throws Exception{
        var owner=account();var reviewer=account();var other=account();
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",reviewer.userId);
        var admin=login(reviewer.email,PASSWORD);
        String path="/me/account-requests",queue="/admin/account-requests";
        var apply=new LinkedHashMap<>(proof());apply.put("changeType","DEACTIVATE");
        assertEquals(403,owner.send("GET",queue,null,false).statusCode());
        var first=data(owner.send("POST",path,apply,true)).get("requestId").asText();
        assertEquals(409,owner.send("POST",path,apply,true).statusCode());
        assertEquals(404,other.send("POST",path+"/"+first+"/cancel",Map.of(),true).statusCode());
        assertEquals(204,owner.send("POST",path+"/"+first+"/cancel",Map.of(),true).statusCode());
        String id=data(owner.send("POST",path,apply,true)).get("requestId").asText();
        String decision=queue+"/"+id+"/decision";
        var approve=Map.of("accept",true,"confirmed",true,"explanation","合成账号申请核对");
        assertEquals(403,other.send("POST",decision,approve,true).statusCode());
        assertEquals(204,admin.send("POST",decision,approve,true).statusCode());
        assertEquals(409,admin.send("POST",decision,approve,true).statusCode());
        assertEquals("DISABLED",state(owner.userId).status());
        assertEquals(401,owner.send("GET","/me",null,false).statusCode());
        assertEquals(204,admin.send("POST",queue+"/"+id+"/restore",approve,true).statusCode());
        assertEquals(409,admin.send("POST",queue+"/"+id+"/restore",approve,true).statusCode());
        var restored=login(owner.email,PASSWORD);
        apply.put("changeType","CLOSE");
        String last=data(restored.send("POST",path,apply,true)).get("requestId").asText();
        assertEquals(204,admin.send("POST",queue+"/"+last+"/decision",approve,true).statusCode());
        assertEquals("CLOSING",state(owner.userId).status());
        assertEquals(409,admin.send("POST",queue+"/"+last+"/restore",approve,true).statusCode());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM user_profiles WHERE user_id=?",Integer.class,owner.userId));
        assertEquals(3,jdbc.queryForObject("SELECT COUNT(*) FROM account_status_actions WHERE user_id=?",Integer.class,owner.userId));
    }

}

/** Separate limit bucket/context so other security scenarios do not weaken this real check. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000",
    "app.auth-rate-limit.logins-per-minute=1000",
    "app.auth-rate-limit.security-actions-per-minute=2"})
class AccountSecurityRateLimitApiIT {
    @LocalServerPort int port;
    @Test void sensitiveEndpointsShareALimitAndEncodedPathsDoNotBypassIt() throws Exception {
        var client=HttpClient.newHttpClient();
        String[] paths={"/me/%70assword","/me/sessions/revoke","/me/password"};
        for (int i=0;i<paths.length;i++) {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+paths[i]))
                .timeout(Duration.ofSeconds(10)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            assertEquals(i<2?403:429,response.statusCode(),response.body());
            if (i==2) assertEquals("60",response.headers().firstValue("retry-after").orElseThrow());
        }
    }
}
