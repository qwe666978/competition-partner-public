package com.competitionpartner;

import java.net.*;
import java.net.http.*;
import java.sql.Connection;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP and MySQL; unpublished drafts must remain isolated even from another administrator. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000",
    "app.auth-rate-limit.logins-per-minute=1000",
    "app.auth-rate-limit.security-actions-per-minute=1000"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CompetitionDraftApiIT {
    private static final String ROOT="/me/competition-drafts";
    private static final String PASSWORD="Competition-test-passphrase-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    private final ObjectMapper json=new ObjectMapper();
    private final Set<String> createdEmails=ConcurrentHashMap.newKeySet();

    @BeforeAll void requireDedicatedRealMySql() throws Exception {
        assertEquals("competition_partner_test",jdbc.queryForObject("SELECT DATABASE()",String.class));
        try (Connection connection=dataSource.getConnection()) {
            assertEquals("MySQL",connection.getMetaData().getDatabaseProductName());
        }
    }

    @AfterEach void removeOnlyObjectsOwnedByThisTestsAccounts() {
        for (String email:createdEmails) {
            // V6 favorites reference both users and scopes; only this test's identities are selected.
            jdbc.update("DELETE f FROM competition_favorites f JOIN users u ON u.id=f.user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE f FROM competition_favorites f JOIN competition_scopes s ON s.id=f.scope_id JOIN users u ON u.id=s.owner_user_id WHERE u.email_normalized=?",email);
            // V5 pointers reference immutable revisions; release only this test owner's references first.
            jdbc.update("UPDATE competition_scopes s JOIN users u ON u.id=s.owner_user_id SET s.current_revision_id=NULL,s.approved_revision_id=NULL WHERE u.email_normalized=?",email);
            jdbc.update("DELETE l FROM competition_links l JOIN competition_revisions r ON r.id=l.revision_id JOIN competition_scopes s ON s.id=r.scope_id JOIN users u ON u.id=s.owner_user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE r FROM competition_revisions r JOIN competition_scopes s ON s.id=r.scope_id JOIN users u ON u.id=s.owner_user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE s FROM competition_scopes s JOIN users u ON u.id=s.owner_user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE e FROM competition_events e JOIN users u ON u.id=e.owner_user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE s FROM competition_series s JOIN users u ON u.id=s.owner_user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE r FROM user_roles r JOIN users u ON u.id=r.user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE p FROM user_profiles p JOIN users u ON u.id=p.user_id WHERE u.email_normalized=?",email);
            jdbc.update("DELETE FROM users WHERE email_normalized=?",email);
        }
        createdEmails.clear();
    }

    private final class Browser {
        final HttpClient client=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL))
            .connectTimeout(Duration.ofSeconds(5)).build();
        String csrf;
        String email;
        long userId;
        HttpResponse<String> send(String method,String path,Object body,boolean withCsrf) throws Exception {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path))
                .timeout(Duration.ofSeconds(20));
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
        void login() throws Exception {
            refreshCsrf();
            var response=send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true);
            assertEquals(200,response.statusCode(),"Test account login must succeed");
            userId=Long.parseLong(data(response).get("id").asText());
            refreshCsrf();
        }
        JsonNode read(String id) throws Exception {
            var response=send("GET",ROOT+"/"+id,null,false);
            assertEquals(200,response.statusCode(),response.body());
            return data(response);
        }
    }

    private JsonNode data(HttpResponse<String> response) { return json.readTree(response.body()).get("data"); }
    private Browser account() throws Exception {
        var browser=new Browser();
        browser.email="competition-"+UUID.randomUUID()+"@example.invalid";
        createdEmails.add(browser.email);
        browser.refreshCsrf();
        var response=browser.send("POST","/auth/register",Map.of("email",browser.email,"password",PASSWORD,
            "nickname","赛事草稿接口测试者","ageBand","ADULT"),true);
        assertEquals(201,response.statusCode(),"Isolated test registration must succeed");
        browser.login();
        return browser;
    }
    private Browser secondSession(Browser account) throws Exception {
        var browser=new Browser(); browser.email=account.email; browser.login(); return browser;
    }
    private Map<String,Object> identity(String series,String edition,String scope) {
        var result=new LinkedHashMap<String,Object>();
        result.put("seriesName",series); result.put("organizer","测试主办方（非官方核验）");
        result.put("editionCode",edition); result.put("editionName",edition+"届");
        result.put("scopeCode",scope); result.put("scopeName","MAIN".equals(scope)?null:scope+"测试赛道");
        return result;
    }
    private Map<String,Object> content() {
        var result=new LinkedHashMap<String,Object>();
        result.put("title","测试草稿（非真实赛事）"); result.put("categoryCode","TECHNOLOGY");
        result.put("summary",null); result.put("eligibilityText",null);
        result.put("entryMode","UNKNOWN"); result.put("minMembers",null); result.put("maxMembers",null);
        result.put("locationMode","UNKNOWN"); result.put("locationText",null);
        for (String field:List.of("registrationOpensAt","registrationClosesAt","startsAt","endsAt")) result.put(field,null);
        result.put("timeZone","Asia/Shanghai"); result.put("announcementUrl",null); result.put("registrationUrl",null);
        result.put("sourceObservedAt",null);
        return result;
    }
    private Map<String,Object> populated() {
        var body=content();
        body.put("title","  测试标题  "); body.put("summary","  测试介绍  ");
        body.put("eligibilityText","资格须本人和官方确认，不保证符合"); body.put("entryMode","TEAM");
        body.put("minMembers",2); body.put("maxMembers",5); body.put("locationMode","HYBRID");
        body.put("locationText","  测试城市  ");
        body.put("registrationOpensAt","2027-01-01T08:00:00+08:00");
        body.put("registrationClosesAt","2027-01-31T08:00:00+08:00");
        body.put("startsAt","2027-02-01T08:00:00+08:00"); body.put("endsAt","2027-02-02T08:00:00+08:00");
        body.put("announcementUrl","https://example.org/announcement?edition=2027");
        body.put("registrationUrl","https://signup.example.com/register");
        body.put("sourceObservedAt","2025-01-01T08:00:00+08:00");
        return body;
    }
    private Map<String,Object> createBody(Map<String,Object> identity,Map<String,Object> content) {
        return new LinkedHashMap<>(Map.of("identity",identity,"content",content));
    }
    private JsonNode create(Browser browser,Map<String,Object> identity,Map<String,Object> content) throws Exception {
        var response=browser.send("POST",ROOT,createBody(identity,content),true);
        assertEquals(201,response.statusCode(),response.body()); return data(response);
    }
    private JsonNode create(Browser browser,Map<String,Object> content) throws Exception {
        return create(browser,identity("测试系列-"+UUID.randomUUID(),"2027","MAIN"),content);
    }
    private Map<String,Object> update(long version,Map<String,Object> content) {
        return new LinkedHashMap<>(Map.of("expectedVersion",version,"content",content));
    }
    private List<List<Map<String,Object>>> snapshot(long owner) {
        return List.of(
            jdbc.queryForList("SELECT * FROM competition_series WHERE owner_user_id=? ORDER BY id",owner),
            jdbc.queryForList("SELECT * FROM competition_events WHERE owner_user_id=? ORDER BY id",owner),
            jdbc.queryForList("SELECT * FROM competition_scopes WHERE owner_user_id=? ORDER BY id",owner),
            jdbc.queryForList("SELECT r.* FROM competition_revisions r JOIN competition_scopes s ON s.id=r.scope_id WHERE s.owner_user_id=? ORDER BY r.id",owner),
            jdbc.queryForList("SELECT l.* FROM competition_links l JOIN competition_revisions r ON r.id=l.revision_id JOIN competition_scopes s ON s.id=r.scope_id WHERE s.owner_user_id=? ORDER BY l.revision_id,l.link_type",owner));
    }
    private void assertError(HttpResponse<String> response,int status,String code) {
        assertEquals(status,response.statusCode(),response.body());
        assertEquals(code,json.readTree(response.body()).get("code").asText(),response.body());
    }
    private void rejectContent(Browser browser,String id,Consumer<Map<String,Object>> mutate) throws Exception {
        var before=browser.read(id); var database=snapshot(browser.userId);
        var next=populated(); mutate.accept(next);
        var response=browser.send("PUT",ROOT+"/"+id,update(before.get("version").asLong(),next),true);
        assertEquals(400,response.statusCode(),response.body());
        assertEquals(before,browser.read(id)); assertEquals(database,snapshot(browser.userId));
    }

    @Test void categoryDictionaryIsPublicAndContainsAllRequiredDomains() throws Exception {
        var response=new Browser().send("GET","/competition-categories",null,false);
        assertEquals(200,response.statusCode(),response.body());
        var codes=new HashSet<String>();
        for (JsonNode category:data(response)) { assertTrue(codes.add(category.get("code").asText())); assertFalse(category.get("name").asText().isBlank()); }
        assertEquals(Set.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS","SPORTS","ESPORTS","OTHER"),codes);
        assertEquals(7,data(response).size());
    }

    @Test void anonymousRequestsCannotReadOrCreatePrivateDrafts() throws Exception {
        var anonymous=new Browser();
        assertEquals(401,anonymous.send("GET",ROOT,null,false).statusCode());
        assertEquals(401,anonymous.send("GET",ROOT+"/1",null,false).statusCode());
        var request=createBody(identity("匿名测试","2027","MAIN"),content());
        assertEquals(403,anonymous.send("POST",ROOT,request,false).statusCode());
        anonymous.refreshCsrf();
        assertEquals(401,anonymous.send("POST",ROOT,request,true).statusCode());
    }

    @Test void newOwnerStartsWithAnEmptyBoundedPage() throws Exception {
        var browser=account(); var response=browser.send("GET",ROOT,null,false);
        assertEquals(200,response.statusCode(),response.body()); var page=data(response);
        assertEquals(0,page.get("total").asLong()); assertEquals(0,page.get("items").size());
        assertEquals(1,page.get("page").asInt()); assertEquals(20,page.get("size").asInt());
    }

    @Test void creationPersistsSeparateIdentitiesLinksAndUtcTimesWithoutVerification() throws Exception {
        var browser=account(); var draft=create(browser,populated()); String id=draft.get("id").asText();
        assertTrue(draft.get("id").isTextual()); assertTrue(draft.get("identity").get("seriesId").isTextual());
        assertTrue(draft.get("identity").get("eventId").isTextual());
        assertEquals("DRAFT",draft.get("reviewStatus").asText()); assertEquals("UNPUBLISHED",draft.get("publicationStatus").asText());
        assertEquals(0,draft.get("version").asLong()); assertTrue(draft.get("sourceVerifiedAt").isNull());
        assertEquals("测试标题",draft.get("content").get("title").asText());
        assertEquals("测试介绍",draft.get("content").get("summary").asText());
        assertEquals("example.org",draft.get("announcementHost").asText()); assertEquals("signup.example.com",draft.get("registrationHost").asText());
        assertEquals(Instant.parse("2027-01-01T00:00:00Z"),Instant.parse(draft.get("content").get("registrationOpensAt").asText()));
        assertEquals(Instant.parse("2025-01-01T00:00:00Z"),Instant.parse(draft.get("content").get("sourceObservedAt").asText()));
        assertEquals(draft,browser.read(id));
        var database=snapshot(browser.userId);
        assertEquals(List.of(1,1,1,1,2),database.stream().map(List::size).toList());
        assertEquals("UNPUBLISHED",jdbc.queryForObject("SELECT publication_status FROM competition_scopes WHERE id=?",String.class,Long.parseLong(id)));
    }

    @Test void missingDetailsStayUnknownAndOptionalWhitespaceBecomesNull() throws Exception {
        var browser=account(); var request=content(); request.put("summary","  "); request.put("eligibilityText","");
        request.put("locationText","\t"); request.put("announcementUrl"," "); request.put("registrationUrl","");
        var draft=create(browser,request); var value=draft.get("content");
        for (String field:List.of("summary","eligibilityText","locationText","announcementUrl","registrationUrl","registrationOpensAt","registrationClosesAt","startsAt","endsAt","sourceObservedAt","minMembers","maxMembers")) assertTrue(value.get(field).isNull(),field);
        assertEquals("UNKNOWN",value.get("entryMode").asText()); assertEquals("UNKNOWN",value.get("locationMode").asText());
        assertEquals("MAIN",draft.get("identity").get("scopeCode").asText()); assertTrue(draft.get("identity").get("scopeName").isNull());
        assertTrue(draft.get("announcementHost").isNull()); assertTrue(draft.get("registrationHost").isNull());
        assertEquals(0,snapshot(browser.userId).get(4).size());
    }

    @Test void contentAndBothLinksUpdateAndClearAsOneVersion() throws Exception {
        var browser=account(); var first=create(browser,populated()); String id=first.get("id").asText();
        var next=content(); next.put("title","仅保存新公告"); next.put("announcementUrl","https://news.example.com/new");
        var response=browser.send("PUT",ROOT+"/"+id,update(0,next),true);
        assertEquals(200,response.statusCode(),response.body()); var saved=data(response);
        assertEquals(1,saved.get("version").asLong()); assertEquals(first.get("identity"),saved.get("identity"));
        assertEquals("news.example.com",saved.get("announcementHost").asText()); assertTrue(saved.get("registrationHost").isNull());
        assertEquals(saved,browser.read(id)); assertEquals(1,snapshot(browser.userId).get(4).size());
        response=browser.send("PUT",ROOT+"/"+id,update(1,content()),true);
        assertEquals(200,response.statusCode(),response.body()); assertEquals(2,data(response).get("version").asLong());
        assertEquals(0,snapshot(browser.userId).get(4).size());
    }

    @Test void seriesAndEditionsAreReusedWithoutMergingDistinctTracksOrYears() throws Exception {
        var browser=account(); String name="重复使用的测试系列";
        var first=create(browser,identity(name,"2027","MAIN"),content());
        var track=create(browser,identity(name,"2027","ART"),populated());
        var anotherYear=create(browser,identity(name,"2028","MAIN"),content());
        assertEquals(first.get("identity").get("seriesId"),track.get("identity").get("seriesId"));
        assertEquals(first.get("identity").get("seriesId"),anotherYear.get("identity").get("seriesId"));
        assertEquals(first.get("identity").get("eventId"),track.get("identity").get("eventId"));
        assertNotEquals(first.get("identity").get("eventId"),anotherYear.get("identity").get("eventId"));
        assertNotEquals(first.get("id"),track.get("id"));
        assertEquals(List.of(1,2,3,3,2),snapshot(browser.userId).stream().map(List::size).toList());
        assertTrue(browser.read(first.get("id").asText()).get("content").get("announcementUrl").isNull());
    }

    @Test void differentAuthorsAreNotMergedOrAllowedToAccessEachOthersDrafts() throws Exception {
        var alice=account(); var bob=account(); var same=identity("相同名字的未核验系列","2027","MAIN");
        var a=create(alice,same,content()); var b=create(bob,same,content());
        assertNotEquals(a.get("identity").get("seriesId"),b.get("identity").get("seriesId"));
        assertEquals(404,bob.send("GET",ROOT+"/"+a.get("id").asText(),null,false).statusCode());
        assertEquals(404,bob.send("PUT",ROOT+"/"+a.get("id").asText(),update(0,populated()),true).statusCode());
        var page=data(bob.send("GET",ROOT,null,false));
        assertEquals(1,page.get("total").asInt()); assertEquals(b.get("id"),page.get("items").get(0).get("id"));
        assertEquals(a,alice.read(a.get("id").asText()));
    }

    @Test void adminRoleDoesNotBypassOwnershipOnPersonalDraftEndpoints() throws Exception {
        var owner=account(); var admin=account(); var draft=create(owner,populated()); String id=draft.get("id").asText();
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",admin.userId);
        admin.login(); // Role changes revoke old snapshots; refresh through the real login flow.
        assertEquals(404,admin.send("GET",ROOT+"/"+id,null,false).statusCode());
        assertEquals(404,admin.send("PUT",ROOT+"/"+id,update(0,content()),true).statusCode());
        assertEquals(draft,owner.read(id));
    }

    @Test void csrfIsRequiredAndRejectedWritesLeaveNoPartialData() throws Exception {
        var browser=account(); var before=snapshot(browser.userId);
        var response=browser.send("POST",ROOT,createBody(identity("CSRF测试","2027","MAIN"),populated()),false);
        assertEquals(403,response.statusCode()); assertEquals(before,snapshot(browser.userId));
        var draft=create(browser,populated()); before=snapshot(browser.userId);
        assertEquals(403,browser.send("PUT",ROOT+"/"+draft.get("id").asText(),update(0,content()),false).statusCode());
        assertEquals(before,snapshot(browser.userId));
    }

    @Test void identityRulesAndLengthsRejectInvalidCreatesWithoutOrphanParents() throws Exception {
        var browser=account(); var before=snapshot(browser.userId);
        var cases=List.<Consumer<Map<String,Object>>>of(
            value -> value.put("seriesName"," "),value -> value.put("seriesName","x".repeat(161)),
            value -> value.put("organizer",""),value -> value.put("editionName","x".repeat(101)),
            value -> value.put("editionCode","bad code"),value -> value.put("scopeCode","bad/track"),
            value -> value.put("scopeCode","x".repeat(41)),value -> value.put("scopeName","不应出现的MAIN赛道名"),
            value -> { value.put("scopeCode","TRACK"); value.put("scopeName",null); });
        for (var mutate:cases) {
            var value=identity("身份校验测试","2027","MAIN"); mutate.accept(value);
            var response=browser.send("POST",ROOT,createBody(value,content()),true);
            assertEquals(400,response.statusCode(),response.body()); assertEquals(before,snapshot(browser.userId));
        }
    }

    @Test void unknownCategoryZoneAndEnumsCannotChangeAnExistingDraft() throws Exception {
        var browser=account(); String id=create(browser,populated()).get("id").asText();
        rejectContent(browser,id,value -> value.put("categoryCode","FORGED"));
        rejectContent(browser,id,value -> value.put("timeZone","Mars/Olympus"));
        rejectContent(browser,id,value -> value.put("timeZone",""));
        rejectContent(browser,id,value -> value.put("entryMode","AUTO_APPROVED"));
        rejectContent(browser,id,value -> value.put("locationMode","FORGED"));
    }

    @Test void personalTeamAndUnknownMemberRulesHaveDistinctValidCases() throws Exception {
        var browser=account();
        var personal=content(); personal.put("entryMode","INDIVIDUAL"); personal.put("minMembers",1); personal.put("maxMembers",1);
        assertEquals("INDIVIDUAL",create(browser,personal).get("content").get("entryMode").asText());
        var team=content(); team.put("entryMode","TEAM"); team.put("minMembers",1); team.put("maxMembers",100);
        assertEquals(100,create(browser,team).get("content").get("maxMembers").asInt());
        assertTrue(create(browser,content()).get("content").get("minMembers").isNull());
    }

    @Test void invalidMemberRangesIncludingFractionalCountsAreRejected() throws Exception {
        var browser=account(); String id=create(browser,populated()).get("id").asText();
        rejectContent(browser,id,value -> { value.put("entryMode","INDIVIDUAL"); value.put("minMembers",1); value.put("maxMembers",2); });
        rejectContent(browser,id,value -> { value.put("entryMode","UNKNOWN"); value.put("minMembers",null); value.put("maxMembers",1); });
        rejectContent(browser,id,value -> value.put("minMembers",null));
        rejectContent(browser,id,value -> value.put("minMembers",0));
        rejectContent(browser,id,value -> value.put("maxMembers",101));
        rejectContent(browser,id,value -> value.put("minMembers",6));
        rejectContent(browser,id,value -> value.put("minMembers",1.5));
    }

    @Test void timestampOrderOffsetAndFutureObservationValidationPreserveOldData() throws Exception {
        var browser=account(); String id=create(browser,populated()).get("id").asText();
        rejectContent(browser,id,value -> value.put("registrationClosesAt",value.get("registrationOpensAt")));
        rejectContent(browser,id,value -> value.put("registrationOpensAt","2028-01-01T00:00:00Z"));
        rejectContent(browser,id,value -> value.put("endsAt",value.get("startsAt")));
        rejectContent(browser,id,value -> value.put("startsAt","2028-01-01T00:00:00Z"));
        rejectContent(browser,id,value -> value.put("startsAt","2027-02-30T08:00:00Z"));
        rejectContent(browser,id,value -> value.put("startsAt","2027-02-01T08:00:00"));
        rejectContent(browser,id,value -> value.put("sourceObservedAt",Instant.now().plus(Duration.ofDays(1)).toString()));
        rejectContent(browser,id,value -> value.put("startsAt","0999-01-01T00:00:00Z"));
        rejectContent(browser,id,value -> value.put("endsAt","+10000-01-01T00:00:00Z"));
        String[][] windows={{"registrationOpensAt","registrationClosesAt"},{"startsAt","endsAt"}};
        for (String[] window:windows) {
            // Different nanoseconds become equal in DATETIME(6); reject before reaching its CHECK constraint.
            rejectContent(browser,id,value -> {
                value.put(window[0],"2050-01-01T00:00:00.000000100Z");
                value.put(window[1],"2050-01-01T00:00:00.000000200Z");
            });
            var before=snapshot(browser.userId); var value=content();
            value.put(window[0],"2050-01-01T00:00:00.000000100Z");
            value.put(window[1],"2050-01-01T00:00:00.000000200Z");
            var response=browser.send("POST",ROOT,createBody(identity("精度拒绝测试-"+UUID.randomUUID(),"2050","MAIN"),value),true);
            assertEquals(400,response.statusCode(),response.body()); assertEquals(before,snapshot(browser.userId));
        }
    }

    @Test void eventDatesBeyond2038RemainValidUtcValues() throws Exception {
        var browser=account(); var value=content();
        value.put("startsAt","2050-01-01T12:30:00.123456+08:00"); value.put("endsAt","2050-01-02T12:30:00.234567+08:00");
        value.put("registrationOpensAt","2049-12-01T12:30:00.123456+08:00");
        value.put("registrationClosesAt","2049-12-31T12:30:00.234567+08:00");
        value.put("sourceObservedAt","2025-01-01T08:00:00.345678+08:00");
        var draft=create(browser,value); var again=browser.read(draft.get("id").asText());
        assertEquals(Instant.parse("2050-01-01T04:30:00.123456Z"),Instant.parse(again.get("content").get("startsAt").asText()));
        assertEquals(Instant.parse("2050-01-02T04:30:00.234567Z"),Instant.parse(again.get("content").get("endsAt").asText()));
        assertEquals(Instant.parse("2049-12-01T04:30:00.123456Z"),Instant.parse(again.get("content").get("registrationOpensAt").asText()));
        assertEquals(Instant.parse("2049-12-31T04:30:00.234567Z"),Instant.parse(again.get("content").get("registrationClosesAt").asText()));
        assertEquals(Instant.parse("2025-01-01T00:00:00.345678Z"),Instant.parse(again.get("content").get("sourceObservedAt").asText()));
    }

    @Test void timestampFieldsRequireOffsetIsoStringsInsteadOfJsonNumbersOrCoercedScalars() throws Exception {
        var browser=account(); String id=create(browser,populated()).get("id").asText();
        var before=browser.read(id); var database=snapshot(browser.userId);
        var invalid=List.of(1704067200L,1704067200.5,"1704067200",true,
            "2027-02-01T08:00:00","2027-02-01","");
        for (String field:List.of("registrationOpensAt","registrationClosesAt","startsAt","endsAt","sourceObservedAt")) {
            for (Object value:invalid) {
                // The other endpoints are null, so temporal order cannot hide a type-coercion bug.
                var next=content(); next.put(field,value);
                var response=browser.send("PUT",ROOT+"/"+id,update(0,next),true);
                assertEquals(400,response.statusCode(),field+" must reject this non-ISO timestamp representation");
                assertEquals(before,browser.read(id)); assertEquals(database,snapshot(browser.userId));
            }
        }
    }

    @Test void unsafeUrlDestinationsAndSchemesCannotReplaceEitherLink() throws Exception {
        var browser=account(); String id=create(browser,populated()).get("id").asText();
        var urls=List.of("javascript:alert(1)","file:///C:/Windows/win.ini","ftp://example.com/file","//example.com/path",
            "https://user:password@example.com/path","https://user@example.com/","http://127.0.0.1/a","http://2130706433/",
            "http://0177.0.0.1/","http://0x7f000001/","http://127.0.0.0x1/","http://0x7f.0x0.0x0.0x1/",
            "http://[::1]/","http://localhost/a","http://local/a",
            "http://service.local/a","http://service.internal/a","http://home.arpa/a","http://router.home.arpa/a",
            "https://example.com:8080/a",
            "https://example.com\\@evil.example/a","https://example.com/a b","https://example.com/a\nheader",
            "https://%31%32%37.0.0.1/a","https://example.com:0/a");
        for (String url:urls) for (String field:List.of("announcementUrl","registrationUrl"))
            rejectContent(browser,id,value -> value.put(field,url));
    }

    @Test void permittedHttpHttpsAndPunycodeDomainsDoNotClaimVerification() throws Exception {
        var browser=account(); var value=content();
        value.put("announcementUrl","http://example.org:80/notice");
        value.put("registrationUrl","https://xn--fsqu00a.xn--0zwm56d:443/form");
        var draft=create(browser,value);
        assertEquals("example.org",draft.get("announcementHost").asText());
        assertEquals("xn--fsqu00a.xn--0zwm56d",draft.get("registrationHost").asText());
        assertTrue(draft.get("sourceVerifiedAt").isNull());
    }

    @Test void unicodeUrlPathsAndQueriesAreStoredAsAsciiWithoutChangingTheHost() throws Exception {
        var browser=account(); var value=content();
        value.put("announcementUrl","https://example.org/公告?label=测试");
        var draft=create(browser,value); String id=draft.get("id").asText();
        String expected="https://example.org/%E5%85%AC%E5%91%8A?label=%E6%B5%8B%E8%AF%95";
        assertEquals(expected,draft.get("content").get("announcementUrl").asText());
        assertEquals("example.org",draft.get("announcementHost").asText());
        assertEquals(expected,browser.read(id).get("content").get("announcementUrl").asText());
        assertTrue(draft.get("sourceVerifiedAt").isNull());
    }

    @Test void textLimitsAreValidatedAndHtmlIsPreservedOnlyAsText() throws Exception {
        var browser=account(); var value=content(); value.put("summary","<script>alert('test')</script>");
        String id=create(browser,value).get("id").asText();
        assertEquals(value.get("summary"),browser.read(id).get("content").get("summary").asText());
        rejectContent(browser,id,next -> next.put("title"," "));
        rejectContent(browser,id,next -> next.put("title","x".repeat(161)));
        rejectContent(browser,id,next -> next.put("summary","x".repeat(4001)));
        rejectContent(browser,id,next -> next.put("eligibilityText","x".repeat(2001)));
        rejectContent(browser,id,next -> next.put("locationText","x".repeat(201)));
        rejectContent(browser,id,next -> next.put("announcementUrl","https://example.org/"+"x".repeat(2048)));
    }

    @Test void forgedOwnershipReviewAndVerificationFieldsAreRejected() throws Exception {
        var browser=account(); var before=snapshot(browser.userId);
        for (String field:List.of("userId","role","reviewStatus","publicationStatus","sourceVerifiedAt")) {
            var request=createBody(identity("字段白名单测试","2027","MAIN"),content()); request.put(field,"FORGED");
            assertEquals(400,browser.send("POST",ROOT,request,true).statusCode()); assertEquals(before,snapshot(browser.userId));
        }
        var identity=identity("身份白名单测试","2027","MAIN"); identity.put("seriesId","1");
        assertEquals(400,browser.send("POST",ROOT,createBody(identity,content()),true).statusCode());
        var value=content(); value.put("verifiedBy",browser.userId);
        assertEquals(400,browser.send("POST",ROOT,createBody(identity("内容白名单测试","2027","MAIN"),value),true).statusCode());
        var draft=create(browser,populated()); String id=draft.get("id").asText(); var saved=snapshot(browser.userId);
        var request=update(0,content()); request.put("identity",identity("非法改身份","2028","MAIN"));
        assertEquals(400,browser.send("PUT",ROOT+"/"+id,request,true).statusCode()); assertEquals(saved,snapshot(browser.userId));
    }

    @Test void pageBoundsAndOwnerFilteringPreventUnboundedOrCrossOwnerReads() throws Exception {
        var browser=account(); var other=account();
        var first=create(browser,content()); var second=create(browser,content()); var third=create(browser,content());
        create(other,content());
        var page=data(browser.send("GET",ROOT+"?page=1&size=2",null,false));
        assertEquals(3,page.get("total").asInt()); assertEquals(2,page.get("items").size());
        assertEquals(third.get("id"),page.get("items").get(0).get("id")); assertEquals(second.get("id"),page.get("items").get(1).get("id"));
        page=data(browser.send("GET",ROOT+"?page=2&size=2",null,false));
        assertEquals(1,page.get("items").size()); assertEquals(first.get("id"),page.get("items").get(0).get("id"));
        assertEquals(0,data(browser.send("GET",ROOT+"?page=3&size=2",null,false)).get("items").size());
        for (String query:List.of("page=0","page=-1","size=0","size=51","page=abc","page=999999999999999999999","size=1.5"))
            assertEquals(400,browser.send("GET",ROOT+"?"+query,null,false).statusCode(),query);
    }

    @Test void staleVersionReturnsConflictWithoutChangingContentOrLinks() throws Exception {
        var browser=account(); String id=create(browser,populated()).get("id").asText();
        assertEquals(200,browser.send("PUT",ROOT+"/"+id,update(0,content()),true).statusCode());
        var before=browser.read(id); var database=snapshot(browser.userId);
        assertError(browser.send("PUT",ROOT+"/"+id,update(0,populated()),true),409,"DRAFT_VERSION_CONFLICT");
        assertEquals(before,browser.read(id)); assertEquals(database,snapshot(browser.userId));
    }

    @Test void nonDraftRevisionCannotBeEditedThroughTheDraftApi() throws Exception {
        var browser=account(); String id=create(browser,populated()).get("id").asText();
        jdbc.update("UPDATE competition_revisions SET review_status='PENDING' WHERE scope_id=?",Long.parseLong(id));
        var before=snapshot(browser.userId);
        assertError(browser.send("PUT",ROOT+"/"+id,update(0,content()),true),409,"DRAFT_NOT_EDITABLE");
        assertEquals(before,snapshot(browser.userId));
    }

    @Test void duplicateScopeAndInconsistentEditionNamesCannotOverwriteExistingObjects() throws Exception {
        var browser=account(); var identity=identity("重复范围测试","2027","MAIN");
        var first=create(browser,identity,populated()); var before=snapshot(browser.userId);
        assertError(browser.send("POST",ROOT,createBody(identity,content()),true),409,"DRAFT_ALREADY_EXISTS");
        assertEquals(before,snapshot(browser.userId));
        var conflict=new LinkedHashMap<>(identity); conflict.put("editionName","不一致届次名"); conflict.put("scopeCode","TRACK"); conflict.put("scopeName","测试赛道");
        assertError(browser.send("POST",ROOT,createBody(conflict,content()),true),409,"EVENT_IDENTITY_CONFLICT");
        assertEquals(before,snapshot(browser.userId)); assertEquals(first,browser.read(first.get("id").asText()));
    }

    @Test void simultaneousDuplicateCreatesProduceOneDraftAndNoPartialOrDuplicateParents() throws Exception {
        var browser=account(); var other=secondSession(browser);
        var request=createBody(identity("并发创建测试","2027","MAIN"),populated());
        var barrier=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var left=workers.submit(() -> { barrier.await(); return browser.send("POST",ROOT,request,true); });
            var right=workers.submit(() -> { barrier.await(); return other.send("POST",ROOT,request,true); });
            var a=left.get(40,TimeUnit.SECONDS); var b=right.get(40,TimeUnit.SECONDS);
            assertEquals(Set.of(201,409),new HashSet<>(List.of(a.statusCode(),b.statusCode())));
            assertEquals("DRAFT_ALREADY_EXISTS",json.readTree(a.statusCode()==409?a.body():b.body()).get("code").asText());
            assertEquals(List.of(1,1,1,1,2),snapshot(browser.userId).stream().map(List::size).toList());
        } finally { workers.shutdownNow(); }
    }

    @Test void simultaneousDifferentTracksReuseTheSameNewSeriesAndEdition() throws Exception {
        var browser=account(); var other=secondSession(browser);
        String series="并发不同赛道的同一新系列";
        var first=createBody(identity(series,"2027","TRACK_A"),content());
        var second=createBody(identity(series,"2027","TRACK_B"),populated());
        var barrier=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var left=workers.submit(() -> { barrier.await(); return browser.send("POST",ROOT,first,true); });
            var right=workers.submit(() -> { barrier.await(); return other.send("POST",ROOT,second,true); });
            var a=left.get(40,TimeUnit.SECONDS); var b=right.get(40,TimeUnit.SECONDS);
            assertEquals(201,a.statusCode(),a.body()); assertEquals(201,b.statusCode(),b.body());
            var leftDraft=data(a); var rightDraft=data(b);
            assertEquals(leftDraft.get("identity").get("seriesId"),rightDraft.get("identity").get("seriesId"));
            assertEquals(leftDraft.get("identity").get("eventId"),rightDraft.get("identity").get("eventId"));
            assertNotEquals(leftDraft.get("id"),rightDraft.get("id"));
            assertEquals(leftDraft,browser.read(leftDraft.get("id").asText()));
            assertEquals(rightDraft,browser.read(rightDraft.get("id").asText()));
            assertEquals(List.of(1,1,2,2,2),snapshot(browser.userId).stream().map(List::size).toList());
        } finally { workers.shutdownNow(); }
    }

    @Test void simultaneousSameVersionUpdatesHaveOneWholeCommittedWinner() throws Exception {
        var browser=account(); var other=secondSession(browser); String id=create(browser,populated()).get("id").asText();
        var first=content(); first.put("title","无链接版本");
        var second=populated(); second.put("title","双链接版本");
        var barrier=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var left=workers.submit(() -> { barrier.await(); return browser.send("PUT",ROOT+"/"+id,update(0,first),true); });
            var right=workers.submit(() -> { barrier.await(); return other.send("PUT",ROOT+"/"+id,update(0,second),true); });
            var a=left.get(40,TimeUnit.SECONDS); var b=right.get(40,TimeUnit.SECONDS);
            assertEquals(Set.of(200,409),new HashSet<>(List.of(a.statusCode(),b.statusCode())));
            var winner=data(a.statusCode()==200?a:b); assertEquals(1,winner.get("version").asLong());
            assertEquals(winner,browser.read(id));
            int links="双链接版本".equals(winner.get("content").get("title").asText())?2:0;
            assertEquals(links,snapshot(browser.userId).get(4).size());
        } finally { workers.shutdownNow(); }
    }

    @Test void nonexistentMalformedAndOverflowIdsNeverBecomeInternalErrors() throws Exception {
        var browser=account();
        for (String id:List.of("999999999999999999","abc","-1","999999999999999999999999")) {
            var read=browser.send("GET",ROOT+"/"+id,null,false);
            assertTrue(Set.of(400,404).contains(read.statusCode()),"Invalid ID read must return controlled 400/404");
            var write=browser.send("PUT",ROOT+"/"+id,update(0,content()),true);
            assertTrue(Set.of(400,404).contains(write.statusCode()),"Invalid ID write must return controlled 400/404");
        }
    }

    @Test void draftsStayPrivateWhenApprovedPublicReadsExist() throws Exception {
        var owner=account(); var anonymous=new Browser(); String id=create(owner,populated()).get("id").asText();
        // Public routes now exist, but a DRAFT must remain absent even for its logged-in author.
        for (Browser reader:List.of(anonymous,owner)) {
            var listed=reader.send("GET","/competitions?size=50",null,false);
            assertEquals(200,listed.statusCode(),listed.body());
            for (JsonNode item:data(listed).get("items")) assertNotEquals(id,item.get("id").asText(),"A private draft cannot appear in the public list");
            assertEquals(404,reader.send("GET","/competitions/"+id,null,false).statusCode());
        }
        // Link IDs are not scope IDs: use only links belonging to this private draft.
        var links=jdbc.queryForList("SELECT l.id FROM competition_links l JOIN competition_revisions r ON r.id=l.revision_id WHERE r.scope_id=?",Long.class,Long.parseLong(id));
        assertFalse(links.isEmpty());
        for (Long link:links) for (Browser reader:List.of(anonymous,owner))
            assertEquals(404,reader.send("GET","/competition-links/"+link,null,false).statusCode());
        String privatePath="/competition-drafts/"+id;
        assertTrue(Set.of(401,404).contains(anonymous.send("GET",privatePath,null,false).statusCode()),privatePath);
        assertEquals(404,owner.send("GET",privatePath,null,false).statusCode(),privatePath);
    }

    @Test void disabledAccountsLosePrivateAccessButCanStillReadPublicCategories() throws Exception {
        var browser=account(); String id=create(browser,populated()).get("id").asText();
        jdbc.update("UPDATE users SET status='DISABLED' WHERE id=?",browser.userId);
        var before=snapshot(browser.userId);
        assertEquals(200,browser.send("GET","/competition-categories",null,false).statusCode());
        assertEquals(401,browser.send("GET",ROOT+"/"+id,null,false).statusCode());
        assertEquals(401,browser.send("PUT",ROOT+"/"+id,update(0,content()),true).statusCode());
        assertEquals(before,snapshot(browser.userId));
    }

    @Test void realDatabaseConstraintsPreventCrossOwnerParentsAndNegativeVersions() throws Exception {
        var owner=account(); var other=account(); var draft=create(owner,populated());
        long scope=Long.parseLong(draft.get("id").asText()); long event=Long.parseLong(draft.get("identity").get("eventId").asText());
        var before=snapshot(owner.userId);
        assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE competition_scopes SET owner_user_id=? WHERE id=?",other.userId,scope));
        assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE competition_events SET owner_user_id=? WHERE id=?",other.userId,event));
        assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE competition_revisions SET submitted_by=? WHERE scope_id=?",other.userId,scope));
        assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE competition_revisions SET version=-1 WHERE scope_id=?",scope));
        assertEquals(before,snapshot(owner.userId));
    }
}
