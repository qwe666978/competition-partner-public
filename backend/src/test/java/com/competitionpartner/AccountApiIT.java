package com.competitionpartner;

import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP + session cookies + MySQL. No mock security context or in-memory database. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AccountApiIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    private final ObjectMapper json=new ObjectMapper();
    private final Set<String> createdEmails=ConcurrentHashMap.newKeySet();
    private static final String PASSWORD="Integration-passphrase-42";

    @BeforeAll void requireIsolatedTestDatabase() {
        assertEquals("competition_partner_test",jdbc.queryForObject("SELECT DATABASE()",String.class),"Integration tests must use the dedicated test database");
    }
    @AfterEach void cleanOnlyAccountsCreatedByThisTest() {
        for (String email:createdEmails) {
            jdbc.update("DELETE r FROM user_roles r JOIN users u ON u.id=r.user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE p FROM user_profiles p JOIN users u ON u.id=p.user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE FROM users WHERE email_normalized=?",email);
        }
        createdEmails.clear();
    }
    class Browser {
        final CookieManager cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);
        final HttpClient client=HttpClient.newBuilder().cookieHandler(cookies).build();
        String csrf;
        HttpResponse<String> send(String method,String path,Object body,boolean includeCsrf) throws Exception {
            var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path));
            if (includeCsrf && csrf!=null) builder.header("X-CSRF-TOKEN",csrf);
            builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            if (body!=null) builder.header("Content-Type","application/json");
            return client.send(builder.build(),HttpResponse.BodyHandlers.ofString());
        }
        void csrf() throws Exception { var response=send("GET","/auth/csrf",null,false); assertEquals(200,response.statusCode()); csrf=data(response).get("token").asText(); }
        JsonNode login(String email) throws Exception {
            csrf(); var response=send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true);
            assertEquals(200,response.statusCode(),response.body()); csrf(); return data(response);
        }
    }
    String email() { String email="test-"+UUID.randomUUID()+"@example.invalid"; createdEmails.add(email); return email; }
    Map<String,Object> registration(String email) { return Map.of("email",email,"password",PASSWORD,"nickname","测试伙伴","ageBand","ADULT"); }
    JsonNode data(HttpResponse<String> response) { return json.readTree(response.body()).get("data"); }
    void register(Browser browser,String email) throws Exception {
        browser.csrf(); var response=browser.send("POST","/auth/register",registration(email),true);
        assertEquals(201,response.statusCode(),response.body());
    }

    @ParameterizedTest(name="register and sign in with six characters, case {index}")
    @ValueSource(strings={"834705","abcdef","!@#$%^","x5_7+b","😀😀😀😀😀😀"})
    void sixCharacterRegistrationAndLogin(String password) throws Exception {
        var browser = new Browser();
        String email = email();
        var request = new HashMap<>(registration(email));
        request.put("password", password);
        browser.csrf();
        assertEquals(201, browser.send("POST", "/auth/register", request, true).statusCode());
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE email_normalized=?", String.class, email);
        assertTrue(encoder.matches(password, hash));
        browser.csrf();
        var login = browser.send("POST", "/auth/login", Map.of("email", email, "password", password), true);
        assertEquals(200, login.statusCode());
        assertEquals(email, data(browser.send("GET", "/me", null, false)).get("email").asText());
    }

    @Test void shortAndBlankPasswordsDoNotCreateAccounts() throws Exception {
        var browser = new Browser();
        browser.csrf();
        String email = email();
        var request = new HashMap<>(registration(email));
        for (String password : List.of("12345", "😀😀😀😀😀", "      ")) {
            request.put("password", password);
            assertEquals(400, browser.send("POST", "/auth/register", request, true).statusCode());
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email_normalized=?", Integer.class, email));
    }

    @Test void completeAccountFlowPersistsAndLogsOut() throws Exception {
        var browser=new Browser(); String email=email(); register(browser,email);
        assertEquals(401,browser.send("GET","/me",null,false).statusCode());
        JsonNode me=browser.login(email);
        assertEquals(email,me.get("email").asText()); assertFalse(me.get("emailVerified").asBoolean());
        assertEquals("PRIVATE",me.get("visibility").asText()); assertFalse(me.get("discoverable").asBoolean());
        assertNull(me.get("passwordHash"));
        var update=browser.send("PATCH","/me",Map.of("nickname","新的昵称","bio","准备参加竞赛","expectedVersion",0),true);
        assertEquals(200,update.statusCode(),update.body()); assertEquals(1,data(update).get("version").asLong());
        assertEquals("新的昵称",data(browser.send("GET","/me",null,false)).get("nickname").asText());
        assertEquals("新的昵称",jdbc.queryForObject("SELECT nickname FROM user_profiles WHERE user_id=?",String.class,me.get("id").asText()));
        String hash=jdbc.queryForObject("SELECT password_hash FROM users WHERE email_normalized=?",String.class,email);
        assertNotEquals(PASSWORD,hash); assertTrue(encoder.matches(PASSWORD,hash));
        String session=browser.cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("CP_SESSION")).findFirst().orElseThrow().getValue();
        var logout=browser.send("POST","/auth/logout",null,true); assertEquals(204,logout.statusCode());
        assertEquals(401,browser.send("GET","/me",null,false).statusCode());
        var replay=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me"))
            .header("Cookie","CP_SESSION="+session).GET().build();
        assertEquals(401,HttpClient.newHttpClient().send(replay,HttpResponse.BodyHandlers.ofString()).statusCode());
    }
    @Test void csrfRequiredOnRegisterAndLoginAndProfile() throws Exception {
        var browser=new Browser(); String email=email();
        assertEquals(403,browser.send("POST","/auth/register",registration(email),false).statusCode());
        register(browser,email);
        assertEquals(403,browser.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),false).statusCode());
        browser.login(email);
        assertEquals(403,browser.send("PATCH","/me",Map.of("nickname","伪造","expectedVersion",0),false).statusCode());
        assertEquals(403,browser.send("POST","/auth/logout",null,false).statusCode());
    }
    @Test void loginRotatesSessionAndCsrf() throws Exception {
        var browser=new Browser(); String email=email(); register(browser,email);
        String oldToken=browser.csrf;
        String oldCookie=browser.cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("CP_SESSION")).findFirst().orElseThrow().getValue();
        browser.login(email);
        String newCookie=browser.cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("CP_SESSION")).findFirst().orElseThrow().getValue();
        assertNotEquals(oldCookie,newCookie); assertNotEquals(oldToken,browser.csrf);
        browser.csrf=oldToken;
        assertEquals(403,browser.send("PATCH","/me",Map.of("nickname","旧令牌","expectedVersion",0),true).statusCode());
    }
    @Test void invalidCredentialsAndUnknownAccountShareError() throws Exception {
        var browser=new Browser(); String email=email(); register(browser,email); browser.csrf();
        var a=browser.send("POST","/auth/login",Map.of("email",email,"password","incorrect-passphrase"),true);
        var b=browser.send("POST","/auth/login",Map.of("email","missing-"+email,"password",PASSWORD),true);
        assertEquals(401,a.statusCode()); assertEquals(401,b.statusCode());
        assertEquals(json.readTree(a.body()).get("message"),json.readTree(b.body()).get("message"));
    }
    @Test void profileOwnershipAndRoleCannotBeSuppliedByClient() throws Exception {
        var a=new Browser(); var b=new Browser(); String emailA=email(),emailB=email();
        register(a,emailA); register(b,emailB); a.login(emailA); JsonNode meB=b.login(emailB);
        var forged=a.send("PATCH","/me",Map.of("nickname","攻击者","expectedVersion",0,"userId",meB.get("id").asText(),"roles",List.of("ADMIN")),true);
        assertEquals(400,forged.statusCode(),forged.body());
        assertEquals("测试伙伴",data(b.send("GET","/me",null,false)).get("nickname").asText());
        assertEquals(403,a.send("GET","/admin/users",null,false).statusCode());
    }
    @Test void staleProfileVersionCannotOverwriteChanges() throws Exception {
        var browser=new Browser(); String email=email(); register(browser,email); browser.login(email);
        var body=Map.of("nickname","先保存","expectedVersion",0);
        assertEquals(200,browser.send("PATCH","/me",body,true).statusCode());
        assertEquals(409,browser.send("PATCH","/me",Map.of("nickname","旧页面","expectedVersion",0),true).statusCode());
        assertEquals("先保存",data(browser.send("GET","/me",null,false)).get("nickname").asText());
    }
    @Test void duplicateRegistrationRaceHasOneCommittedAccount() throws Exception {
        String email=email(); var a=new Browser(); var b=new Browser(); a.csrf(); b.csrf();
        var barrier=new CyclicBarrier(2); var pool=Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> left=()->{barrier.await(); return a.send("POST","/auth/register",registration(email),true).statusCode();};
            Callable<Integer> right=()->{barrier.await(); return b.send("POST","/auth/register",registration(email.toUpperCase(Locale.ROOT)),true).statusCode();};
            var x=pool.submit(left); var y=pool.submit(right);
            assertEquals(Set.of(201,409),new HashSet<>(List.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS))));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email_normalized=?",Integer.class,email));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM user_profiles p JOIN users u ON u.id=p.user_id WHERE u.email_normalized=?",Integer.class,email));
        } finally { pool.shutdownNow(); }
    }
    @Test void concurrentProfileUpdatesOnlyOneWins() throws Exception {
        String email=email(); var a=new Browser(); var b=new Browser(); register(a,email); a.login(email); b.login(email);
        var barrier=new CyclicBarrier(2); var pool=Executors.newFixedThreadPool(2);
        try {
            var x=pool.submit(()->{barrier.await(); return a.send("PATCH","/me",Map.of("nickname","并发甲","expectedVersion",0),true).statusCode();});
            var y=pool.submit(()->{barrier.await(); return b.send("PATCH","/me",Map.of("nickname","并发乙","expectedVersion",0),true).statusCode();});
            assertEquals(Set.of(200,409),new HashSet<>(List.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS))));
            assertEquals(1,data(a.send("GET","/me",null,false)).get("version").asLong());
        } finally { pool.shutdownNow(); }
    }
    @Test void disabledAccountCannotUseExistingProfileSession() throws Exception {
        String email=email(); var browser=new Browser(); register(browser,email); browser.login(email);
        jdbc.update("UPDATE users SET status='DISABLED' WHERE email_normalized=?",email);
        assertEquals(401,browser.send("GET","/me",null,false).statusCode());
        assertEquals(401,browser.send("PATCH","/me",Map.of("nickname","已停用","expectedVersion",0),true).statusCode());
    }
    @Test void minorsAndOversizeUtf8PasswordsAreBlocked() throws Exception {
        var browser=new Browser(); browser.csrf(); String email=email();
        var request=new HashMap<>(registration(email)); request.put("ageBand","TEEN");
        assertEquals(403,browser.send("POST","/auth/register",request,true).statusCode());
        request.put("ageBand","ADULT"); request.put("password","密".repeat(25));
        assertEquals(400,browser.send("POST","/auth/register",request,true).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email_normalized=?",Integer.class,email));
    }
    @Test void sessionCookieIsHttpOnlyAndSameSite() throws Exception {
        var browser=new Browser(); var response=browser.send("GET","/auth/csrf",null,false);
        String cookie=response.headers().firstValue("set-cookie").orElseThrow();
        assertTrue(cookie.contains("HttpOnly")); assertTrue(cookie.contains("SameSite=Lax"));
        assertEquals("no-store",response.headers().firstValue("cache-control").orElseThrow());
        assertNotNull(response.headers().firstValue("x-request-id").orElseThrow());
    }
    @Test void runtimeDatabaseUserCannotAlterSchema() {
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.execute("CREATE TABLE forbidden_runtime_ddl (id BIGINT PRIMARY KEY)"));
    }
    @Test void signedInUnknownResourceAndWrongMethodUseControlledErrors() throws Exception {
        String email=email(); var browser=new Browser(); register(browser,email); browser.login(email);
        var missing=browser.send("GET","/unknown-resource",null,false);
        assertEquals(404,missing.statusCode(),missing.body());
        assertEquals("NOT_FOUND",json.readTree(missing.body()).get("code").asText());
        assertEquals(405,browser.send("POST","/me",Map.of(),true).statusCode());
    }
}
