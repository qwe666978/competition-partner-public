package com.competitionpartner;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** Real HTTP sessions and MySQL; only the business clock is fixed for exact window boundaries. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000",
    "app.auth-rate-limit.logins-per-minute=1000",
    "app.auth-rate-limit.security-actions-per-minute=1000"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CompetitionDiscoveryApiIT {
    private static final String DRAFTS="/me/competition-drafts";
    private static final String REVIEWS="/admin/competition-submissions";
    private static final String FAVORITES="/me/competition-favorites";
    private static final String PASSWORD="Discovery-isolated-passphrase-42";
    private static final Instant NOW=Instant.parse("2026-11-05T10:00:00Z");
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @MockitoBean Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    private final Set<String> emails=ConcurrentHashMap.newKeySet();
    private Browser owner,reviewer;

    @BeforeAll void requireDedicatedRealMySql() throws Exception {
        assertEquals("competition_partner_test",jdbc.queryForObject("SELECT DATABASE()",String.class));
        try (Connection connection=dataSource.getConnection()) {
            assertEquals("MySQL",connection.getMetaData().getDatabaseProductName());
        }
    }
    @BeforeEach void freezeBusinessTime() {
        when(clock.instant()).thenReturn(NOW);
        when(clock.millis()).thenReturn(NOW.toEpochMilli());
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }
    @AfterEach void removeOnlyThisTestsAccountsAndTheirFacts() {
        owner=null; reviewer=null;
        if (emails.isEmpty()) return;
        String names=marks(emails.size());
        List<Long> ids=jdbc.queryForList("SELECT id FROM users WHERE email_normalized IN ("+names+")",Long.class,emails.toArray());
        if (ids.isEmpty()) { emails.clear(); return; }
        String placeholders=marks(ids.size()); Object[] values=ids.toArray();
        String scopes="SELECT id FROM competition_scopes WHERE owner_user_id IN ("+placeholders+")";
        jdbc.update("DELETE FROM competition_favorites WHERE user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM competition_favorites WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("DELETE FROM notifications WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("DELETE FROM notifications WHERE recipient_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM business_idempotency WHERE actor_user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM review_events WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("DELETE FROM competition_review_tasks WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("DELETE FROM published_competition_keys WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE owner_user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE l FROM competition_links l JOIN competition_revisions r ON r.id=l.revision_id JOIN competition_scopes s ON s.id=r.scope_id WHERE s.owner_user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE r FROM competition_revisions r JOIN competition_scopes s ON s.id=r.scope_id WHERE s.owner_user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM competition_scopes WHERE owner_user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM competition_events WHERE owner_user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM competition_series WHERE owner_user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM local_role_provisioning WHERE user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM user_roles WHERE user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM user_profiles WHERE user_id IN ("+placeholders+")",values);
        jdbc.update("DELETE FROM users WHERE id IN ("+placeholders+")",values);
        emails.clear();
    }
    private static String marks(int size) { return String.join(",",Collections.nCopies(size,"?")); }

    private final class Browser {
        final HttpClient client=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL))
            .connectTimeout(Duration.ofSeconds(5)).build();
        String email,csrf; long userId;
        HttpResponse<String> send(String method,String path,Object body,boolean csrfRequired,String key) throws Exception {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(30));
            if (csrfRequired && csrf!=null) request.header("X-CSRF-TOKEN",csrf);
            if (key!=null) request.header("Idempotency-Key",key);
            if (body!=null) request.header("Content-Type","application/json");
            request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            return client.send(request.build(),HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> send(String method,String path,Object body,boolean csrfRequired) throws Exception {
            return send(method,path,body,csrfRequired,null);
        }
        void csrf() throws Exception { csrf=ok(send("GET","/auth/csrf",null,false)).get("token").asText(); }
        void login() throws Exception {
            csrf(); ok(send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true)); csrf();
        }
        JsonNode draft(String id) throws Exception { return ok(send("GET",DRAFTS+"/"+id,null,false)); }
    }
    private Browser account(String... roles) throws Exception {
        var browser=new Browser(); browser.email="discovery-"+UUID.randomUUID()+"@example.invalid"; emails.add(browser.email);
        browser.csrf();
        var registered=browser.send("POST","/auth/register",Map.of("email",browser.email,"password",PASSWORD,
            "nickname","发现与收藏测试者（非真实用户）","ageBand","ADULT"),true);
        assertEquals(201,registered.statusCode(),"Isolated registration failed");
        browser.userId=Long.parseLong(data(registered).get("id").asText());
        for (String role:roles) jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",browser.userId,role);
        if (roles.length>0) jdbc.update("UPDATE users SET security_version=security_version+1 WHERE id=?",browser.userId);
        browser.login(); return browser;
    }
    private Browser session(Browser account) throws Exception {
        var result=new Browser(); result.email=account.email; result.userId=account.userId; result.login(); return result;
    }
    private void actors() throws Exception { if (owner==null) { owner=account(); reviewer=account("MODERATOR"); } }
    private String tag() { return "发现测试-"+UUID.randomUUID(); }
    private JsonNode data(HttpResponse<String> response) { return json.readTree(response.body()).get("data"); }
    private JsonNode ok(HttpResponse<String> response) { assertEquals(200,response.statusCode(),response.body()); return data(response); }
    private String id(JsonNode row) { return row.get("id").asText(); }
    private Map<String,Object> expected(JsonNode row) { return Map.of("expectedVersion",row.get("version").asLong()); }
    private Map<String,Object> content(String title) {
        var value=new LinkedHashMap<String,Object>();
        value.put("title",title+"（非真实赛事）"); value.put("categoryCode","TECHNOLOGY");
        value.put("summary","自动化发现与收藏流程测试，不是真实赛事或官方认证。"); value.put("eligibilityText","测试资格原文，不能保证官方参赛资格。");
        value.put("entryMode","TEAM"); value.put("minMembers",2); value.put("maxMembers",5);
        value.put("locationMode","ONLINE"); value.put("locationText",null);
        value.put("registrationOpensAt",NOW.minusSeconds(3600).toString()); value.put("registrationClosesAt",NOW.plusSeconds(3600).toString());
        value.put("startsAt",null); value.put("endsAt",null); value.put("timeZone","Asia/Shanghai");
        value.put("announcementUrl","https://example.org/discovery-test-notice"); value.put("registrationUrl",null); value.put("sourceObservedAt",null);
        return value;
    }
    private Map<String,Object> identity() {
        var value=new LinkedHashMap<String,Object>(); value.put("seriesName","发现系列-"+UUID.randomUUID());
        value.put("organizer","自动化测试机构（非真实主办方）"); value.put("editionCode","2026");
        value.put("editionName","发现测试届次"); value.put("scopeCode","MAIN"); value.put("scopeName",null); return value;
    }
    private JsonNode create(Map<String,Object> identity,Map<String,Object> content) throws Exception {
        actors(); var response=owner.send("POST",DRAFTS,Map.of("identity",identity,"content",content),true);
        assertEquals(201,response.statusCode(),response.body()); return data(response);
    }
    private JsonNode create(String title,Consumer<Map<String,Object>> mutate) throws Exception {
        var value=content(title); mutate.accept(value); return create(identity(),value);
    }
    private JsonNode action(JsonNode draft,String action) throws Exception {
        ok(owner.send("POST",DRAFTS+"/"+id(draft)+"/"+action,expected(draft),true,UUID.randomUUID().toString())); return owner.draft(id(draft));
    }
    private JsonNode approve(JsonNode draft) throws Exception {
        String path=REVIEWS+"/"+draft.get("revisionId").asText();
        ok(reviewer.send("POST",path+"/claim",expected(draft),true,UUID.randomUUID().toString()));
        var checks=Map.of("sourceChecked",true,"eligibilityChecked",true,"rulesAndDatesChecked",true,"domainsChecked",true,"duplicatesChecked",true);
        ok(reviewer.send("POST",path+"/approve",Map.of("expectedVersion",draft.get("version").asLong(),"checks",checks),true,UUID.randomUUID().toString()));
        return owner.draft(id(draft));
    }
    private JsonNode publish(String title,Consumer<Map<String,Object>> mutate) throws Exception { return approve(action(create(title,mutate),"submit")); }
    private JsonNode publish(String title) throws Exception { return publish(title,value -> {}); }
    private String query(String... pairs) {
        var result=new StringJoiner("&","?","");
        for (int i=0;i<pairs.length;i+=2) result.add(pairs[i]+"="+URLEncoder.encode(pairs[i+1],StandardCharsets.UTF_8));
        return pairs.length==0?"":result.toString();
    }
    private JsonNode list(String... pairs) throws Exception { return ok(new Browser().send("GET","/competitions"+query(pairs),null,false)); }
    private List<String> ids(JsonNode page) { var result=new ArrayList<String>(); for (JsonNode row:page.get("items")) result.add(id(row)); return result; }
    private JsonNode detail(JsonNode row) throws Exception { return ok(new Browser().send("GET","/competitions/"+id(row),null,false)); }
    private JsonNode favorites(Browser user) throws Exception { return ok(user.send("GET",FAVORITES,null,false)); }
    private JsonNode favorite(Browser user,JsonNode row) throws Exception { return ok(user.send("PUT",FAVORITES+"/"+id(row),null,true)); }
    private int favoriteCount(Browser user,JsonNode row) { return jdbc.queryForObject("SELECT COUNT(*) FROM competition_favorites WHERE user_id=? AND scope_id=?",Integer.class,user.userId,Long.parseLong(id(row))); }

    @Test void progressFilterUsesRecordedValuesAndCombinesWithRegistrationAndPagination() throws Exception {
        String token=tag();
        for(String progress:List.of("UNREPORTED","SCHEDULED","ONGOING","ENDED","CANCELLED")) {
            var row=publish(token+progress,v -> v.put("eventProgress",progress));
            assertEquals(List.of(id(row)),ids(list("q",token,"eventProgress",progress,"registrationStatus","OPEN","categoryCode","TECHNOLOGY")));
        }
        publish(token+"second-ended",v -> v.put("eventProgress","ENDED"));
        var first=list("q",token,"eventProgress","ENDED","size","1");
        var second=list("q",token,"eventProgress","ENDED","size","1","page","2");
        assertEquals(2,first.get("total").asInt());assertEquals(2,second.get("total").asInt());
        assertEquals(1,ids(first).size());assertEquals(1,ids(second).size());assertNotEquals(ids(first),ids(second));
        assertEquals(6,list("q",token).get("total").asInt());
        assertEquals(0,list("q",token,"eventProgress","ENDED","registrationStatus","CLOSED").get("total").asInt());
    }
    @Test void progressFilterRejectsUnknownValuesAndDoesNotInferUnknownFromDates() throws Exception {
        String token=tag();var row=publish(token,v -> {v.put("registrationOpensAt",NOW.minusSeconds(7200).toString());v.put("registrationClosesAt",NOW.minusSeconds(3600).toString());});
        assertEquals(List.of(id(row)),ids(list("q",token,"eventProgress","UNREPORTED","registrationStatus","CLOSED")));
        assertTrue(ids(list("q",token,"eventProgress","ENDED")).isEmpty());
        assertEquals(1,list("q",token,"eventProgress"," ").get("total").asInt());
        for(String value:List.of("UNKNOWN","ARCHIVED","ongoing","ENDED' OR 1=1 --"))
            assertEquals(400,new Browser().send("GET","/competitions"+query("eventProgress",value),null,false).statusCode());
    }
    @Test void progressFilterReadsOnlyApprovedVersionAndNeverExposesSuspendedOrArchivedContent() throws Exception {
        String token=tag();var row=publish(token,v -> v.put("eventProgress","ONGOING"));
        var revision=action(row,"revisions");var value=content(token);value.put("eventProgress","ENDED");
        revision=ok(owner.send("PUT",DRAFTS+"/"+id(row),Map.of("expectedVersion",revision.get("version").asLong(),"content",value),true));
        assertEquals(List.of(id(row)),ids(list("q",token,"eventProgress","ONGOING")));
        assertTrue(ids(list("q",token,"eventProgress","ENDED")).isEmpty());
        revision=action(revision,"submit");
        assertTrue(ids(list("q",token,"eventProgress","ONGOING")).isEmpty());
        assertTrue(ids(list("q",token,"eventProgress","ENDED")).isEmpty());
        approve(revision);
        assertEquals(List.of(id(row)),ids(list("q",token,"eventProgress","ENDED")));
        jdbc.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",Long.parseLong(id(row)));
        assertTrue(ids(list("q",token,"eventProgress","ENDED")).isEmpty());
    }
    @Test void keywordSearchFindsApprovedTitleSeriesOrganizerEditionAndTrack() throws Exception {
        String token=tag(); var identity=identity(); identity.put("seriesName",token+"系列"); identity.put("organizer",token+"机构");
        identity.put("editionName",token+"届次"); identity.put("scopeCode","TRACK"); identity.put("scopeName",token+"赛道");
        var published=approve(action(create(identity,content(token+"标题")),"submit"));
        for (String suffix:List.of("标题","系列","机构","届次","赛道")) assertEquals(List.of(id(published)),ids(list("q",token+suffix)),suffix);
    }
    @Test void keywordAndLocationWildcardsAreLiteralRatherThanSqlPatterns() throws Exception {
        String token=tag(); var literal=publish(token+" 100%_!",value -> { value.put("locationMode","OFFLINE");value.put("locationText","场地100%_!测试"); });
        publish(token+" 100anything",value -> { value.put("locationMode","OFFLINE");value.put("locationText","场地100anything测试"); });
        assertEquals(List.of(id(literal)),ids(list("q",token+" 100%_!")));
        assertEquals(List.of(id(literal)),ids(list("q",token,"location","100%_!")));
    }
    @Test void sqlSyntaxInsideSearchIsDataAndDoesNotBroadenResults() throws Exception {
        publish(tag()); assertEquals(0,list("q","' OR 1=1 --").get("total").asLong());
        assertEquals(0,list("location","%' OR 1=1 --").get("total").asLong());
    }
    @Test void combinedCategoryEntryLocationAndRegistrationFiltersUseTheSameCount() throws Exception {
        String token=tag(); var match=publish(token+"目标",value -> {value.put("categoryCode","SPORTS");value.put("locationMode","OFFLINE");value.put("locationText","杭州测试场地");});
        publish(token+"线上",value -> value.put("categoryCode","SPORTS"));
        publish(token+"其他分类",value -> {value.put("locationMode","OFFLINE");value.put("locationText","杭州测试场地");});
        var page=list("q",token,"categoryCode","SPORTS","entryMode","TEAM","locationMode","OFFLINE","location","杭州","registrationStatus","OPEN");
        assertEquals(List.of(id(match)),ids(page)); assertEquals(1,page.get("total").asLong());
    }
    @Test void categoryFiltersCoverAllSixLocallyEnabledCategories() throws Exception {
        String token=tag(); for (String category:List.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS","SPORTS","OTHER")) {
            var row=publish(token+category,value -> value.put("categoryCode",category));
            assertEquals(List.of(id(row)),ids(list("q",token,"categoryCode",category)));
        }
    }
    @Test void individualAndHybridFiltersDoNotTreatUnknownAsAMatch() throws Exception {
        String token=tag(); var row=publish(token,value -> {value.put("entryMode","INDIVIDUAL");value.put("minMembers",1);value.put("maxMembers",1);value.put("locationMode","HYBRID");value.put("locationText","测试地点");});
        assertEquals(List.of(id(row)),ids(list("q",token,"entryMode","INDIVIDUAL","locationMode","HYBRID")));
        assertEquals(0,list("q",token,"entryMode","TEAM").get("total").asLong());
    }
    @Test void filteredPaginationIsStableAndReportsTotalAcrossPages() throws Exception {
        String token=tag(); var first=publish(token+"一"); var second=publish(token+"二"); var third=publish(token+"三");
        var page=list("q",token,"page","1","size","2"); assertEquals(List.of(id(third),id(second)),ids(page)); assertEquals(3,page.get("total").asLong());
        var next=list("q",token,"page","2","size","2"); assertEquals(List.of(id(first)),ids(next)); assertEquals(3,next.get("total").asLong());
        assertTrue(ids(list("q",token,"page","3","size","2")).isEmpty());
    }
    @Test void defaultSortUsesVerificationTimeThenDescendingStableId() throws Exception {
        String token=tag(); var first=publish(token+"较早"); var second=publish(token+"稍后"); var third=publish(token+"最新");
        jdbc.update("UPDATE competition_revisions SET source_verified_at=? WHERE id=?",java.sql.Timestamp.from(NOW.minusSeconds(10)),Long.parseLong(third.get("revisionId").asText()));
        assertEquals(List.of(id(second),id(first),id(third)),ids(list("q",token,"sort","VERIFIED_DESC")));
    }
    @Test void deadlineSortPlacesUnknownLastAndBreaksTiesById() throws Exception {
        String token=tag(); var unknown=publish(token+"未知",value -> value.put("registrationClosesAt",null));
        var later=publish(token+"较晚",value -> value.put("registrationClosesAt",NOW.plusSeconds(7200).toString()));
        var early=publish(token+"较早"); var tied=publish(token+"同截止");
        assertEquals(List.of(id(tied),id(early),id(later),id(unknown)),ids(list("q",token,"sort","DEADLINE_ASC")));
    }
    @Test void exactOpeningIsOpenAndExactClosingIsClosedUsingOneClockInstant() throws Exception {
        String token=tag(); var open=publish(token+"刚开始",value -> value.put("registrationOpensAt",NOW.toString()));
        var closed=publish(token+"刚截止",value -> {value.put("registrationOpensAt",NOW.minusSeconds(7200).toString());value.put("registrationClosesAt",NOW.toString());});
        var future=publish(token+"未开始",value -> {value.put("registrationOpensAt",NOW.plusSeconds(1800).toString());value.put("registrationClosesAt",NOW.plusSeconds(7200).toString());});
        assertEquals(List.of(id(open)),ids(list("q",token,"registrationStatus","OPEN")));
        assertEquals(List.of(id(closed)),ids(list("q",token,"registrationStatus","CLOSED")));
        assertEquals(List.of(id(future)),ids(list("q",token,"registrationStatus","NOT_OPEN")));
        var page=list("q",token); assertEquals(NOW.toString(),page.get("evaluatedAt").asText());
        assertEquals("OPEN",detail(open).get("registrationStatus").asText()); assertEquals("CLOSED",detail(closed).get("registrationStatus").asText());
        assertEquals(NOW.toString(),detail(future).get("evaluatedAt").asText());
    }
    @Test void knownDeadlineClosesRegistrationAcrossSearchDetailAndFavoritesWithoutAnOpeningTime() throws Exception {
        String token=tag(); var noOpen=publish(token+"无开始",value -> {value.put("registrationOpensAt",null);value.put("registrationClosesAt",NOW.minusSeconds(3600).toString());});
        var exact=publish(token+"恰好截止",value -> {value.put("registrationOpensAt",null);value.put("registrationClosesAt",NOW.toString());});
        var futureClose=publish(token+"未来截止",value -> value.put("registrationOpensAt",null));
        var noClose=publish(token+"无截止",value -> value.put("registrationClosesAt",null));
        var both=publish(token+"都未知",value -> {value.put("registrationOpensAt",null);value.put("registrationClosesAt",null);});
        assertEquals(Set.of(id(futureClose),id(noClose),id(both)),new HashSet<>(ids(list("q",token,"registrationStatus","UNKNOWN"))));
        var closed=list("q",token,"registrationStatus","CLOSED");
        assertEquals(Set.of(id(noOpen),id(exact)),new HashSet<>(ids(closed)));
        for(var item:closed.get("items")) assertEquals("CLOSED",item.get("registrationStatus").asText());
        assertEquals(0,list("q",token,"registrationStatus","OPEN").get("total").asLong());
        for (var row:List.of(futureClose,noClose,both)) assertEquals("UNKNOWN",detail(row).get("registrationStatus").asText());
        assertEquals("CLOSED",detail(noOpen).get("registrationStatus").asText());
        assertEquals("CLOSED",detail(exact).get("teamCreationStatus").asText());
        assertEquals("MISSING_DEADLINE",detail(noClose).get("teamCreationStatus").asText());
        assertEquals("AVAILABLE",detail(futureClose).get("teamCreationStatus").asText());
        var viewer=account();
        favorite(viewer,noOpen);
        var saved=favorites(viewer).at("/items/0/competition");
        assertEquals("CLOSED",saved.get("registrationStatus").asText());
        assertTrue(saved.get("registrationOpensAt").isNull());
    }
    @Test void teamActionUsesEventRulesAndSuspensionWinsOverADeadline() throws Exception {
        String token=tag();
        var paused=publish(token+"暂停",value -> {
            value.put("registrationSuspension","SUSPENDED");
            value.put("registrationOpensAt",null);
            value.put("registrationClosesAt",NOW.toString());
        });
        assertEquals(List.of(id(paused)),ids(list("q",token,"registrationStatus","SUSPENDED")));
        assertEquals(0,list("q",token,"registrationStatus","CLOSED").get("total").asLong());
        assertEquals("SUSPENDED",detail(paused).get("teamCreationStatus").asText());
        assertEquals("SUSPENDED",detail(paused).get("registrationStatus").asText());
        for (String end:List.of("ENDED","CANCELLED")) {
            var row=publish(token+end,value -> value.put("eventProgress",end));
            assertEquals(end,detail(row).get("teamCreationStatus").asText());
        }
        var advance=publish(token+"提前组队",value -> value.put("registrationOpensAt",NOW.plusSeconds(10).toString()));
        assertEquals("NOT_OPEN",detail(advance).get("registrationStatus").asText());
        assertEquals("AVAILABLE",detail(advance).get("teamCreationStatus").asText());
    }
    @Test void creatableTeamsAreFilteredBeforePagingAndStillReportRegistrationSeparately() throws Exception {
        String token=tag();
        var unknown=publish(token+"无起点",v -> v.put("registrationOpensAt",null));
        var future=publish(token+"提前组队",v -> v.put("registrationOpensAt",NOW.plusSeconds(60).toString()));
        publish(token+"恰好截止",v -> v.put("registrationClosesAt",NOW.toString()));
        publish(token+"无截止",v -> v.put("registrationClosesAt",null));
        publish(token+"已结束",v -> v.put("eventProgress","ENDED"));
        publish(token+"取消",v -> v.put("eventProgress","CANCELLED"));
        publish(token+"暂停",v -> v.put("registrationSuspension","SUSPENDED"));
        publish(token+"个人",v -> { v.put("entryMode","INDIVIDUAL"); v.put("minMembers",1); v.put("maxMembers",1); });
        create(token+"未公开",v -> {});

        var first=list("q",token,"teamCreatable","true","size","1","page","1");
        var next=list("q",token,"teamCreatable","true","size","1","page","2");
        for (var p:List.of(first,next)) {
            assertEquals(2,p.path("total").asInt());
            assertEquals(1,p.path("items").size());
            assertEquals("AVAILABLE",p.at("/items/0/teamCreationStatus").asText());
        }
        assertEquals(Set.of(id(unknown),id(future)),Set.of(ids(first).get(0),ids(next).get(0)));
        assertEquals(List.of(id(future)),ids(list("q",token,"teamCreatable","true","registrationStatus","NOT_OPEN")));
        assertEquals(List.of(id(unknown)),ids(list("q",token,"teamCreatable","true","registrationStatus","UNKNOWN")));
        assertEquals(8,list("q",token,"teamCreatable","false").get("total").asInt());
        for(var row:list("q",token).get("items"))
            assertEquals(detail(row).get("teamCreationStatus"),row.get("teamCreationStatus"));
        var viewer=account();
        favorite(viewer,unknown);
        assertEquals("AVAILABLE",favorites(viewer).at("/items/0/competition/teamCreationStatus").asText());
    }
    @Test void teamFilterRejectsMalformedOrConflictingInput() throws Exception {
        var browser=new Browser();
        for(var query:List.of("teamCreatable=1","teamCreatable=yes","teamCreatable=true&entryMode=INDIVIDUAL",
                              "teamCreatable=true&teamCreatable=false"))
            assertEquals(400,browser.send("GET","/competitions?"+query,null,false).statusCode(),query);
    }
    @Test void deadlineRangeIsInclusiveAtFromExclusiveAtBeforeAndAcceptsOffsets() throws Exception {
        String token=tag(); var lower=publish(token+"起点");
        publish(token+"终点",value -> value.put("registrationClosesAt",NOW.plusSeconds(7200).toString()));
        publish(token+"未知",value -> value.put("registrationClosesAt",null));
        var page=list("q",token,"closesFrom","2026-11-05T19:00:00+08:00","closesBefore","2026-11-05T20:00:00+08:00");
        assertEquals(List.of(id(lower)),ids(page)); assertEquals(1,page.get("total").asLong());
    }
    @Test void invalidFiltersAndUnboundedPagingReturnControlledBadRequests() throws Exception {
        var browser=new Browser(); for (String[] pair:List.of(new String[]{"q","x".repeat(101)},new String[]{"location","x".repeat(101)},
            new String[]{"categoryCode","NOT_A_CATEGORY"},new String[]{"entryMode","UNKNOWN"},new String[]{"locationMode","UNKNOWN"},
            new String[]{"registrationStatus","INVALID"},new String[]{"sort","title; DROP TABLE users"},new String[]{"page","0"},
            new String[]{"page","2147483648"},new String[]{"size","0"},new String[]{"size","51"},new String[]{"size","1.5"},
            new String[]{"closesFrom","2026-11-05"},new String[]{"closesBefore","2026-11-05T12:00:00"},new String[]{"closesFrom","906240517"})) {
            assertEquals(400,browser.send("GET","/competitions"+query(pair),null,false).statusCode(),Arrays.toString(pair));
        }
        assertEquals(400,browser.send("GET","/competitions"+query("closesFrom",NOW.toString(),"closesBefore",NOW.toString()),null,false).statusCode());
        assertEquals(400,browser.send("GET","/competitions"+query("closesFrom",NOW.plusSeconds(1).toString(),"closesBefore",NOW.toString()),null,false).statusCode());
    }
    @Test void whitespaceIsTrimmedWithoutCreatingASeparateSearchLanguage() throws Exception {
        String token=tag(); var row=publish(token); assertEquals(List.of(id(row)),ids(list("q","  "+token+"  ")));
        assertEquals(list().get("total").asLong(),list("q","   ","location"," ").get("total").asLong());
    }
    @Test void keywordLimitsCountUnicodeCodePointsRatherThanUtf16Units() throws Exception {
        String unicode="\uD83E\uDDEA".repeat(100);
        assertEquals(0,list("q",unicode).get("total").asLong());
        assertEquals(0,list("location",unicode).get("total").asLong());
        var browser=new Browser();
        for (String field:List.of("q","location"))
            assertEquals(400,browser.send("GET","/competitions"+query(field,unicode+"\uD83E\uDDEA"),null,false).statusCode());
    }
    @Test void datesOutsideMySqlRangeAreRejectedBeforeTheQueryRuns() throws Exception {
        var browser=new Browser();
        for (String field:List.of("closesFrom","closesBefore")) for (String value:List.of("0999-12-31T23:59:59Z","+10000-01-01T00:00:00Z"))
            assertEquals(400,browser.send("GET","/competitions"+query(field,value),null,false).statusCode(),field+" "+value);
        assertEquals(0,list("q",tag(),"closesFrom","1000-01-01T00:00:00Z","closesBefore","9999-12-31T23:59:59.999999Z").get("total").asLong());
    }
    @Test void listCountAndReturnedStatusesUseExactlyOneEvaluationInstant() throws Exception {
        String token=tag(); var row=publish(token);
        org.mockito.Mockito.clearInvocations(clock);
        // A second read would move beyond this event's deadline and make the count/status disagree.
        when(clock.instant()).thenReturn(NOW,NOW.plusSeconds(7200));
        var page=list("q",token,"registrationStatus","OPEN");
        assertEquals(NOW.toString(),page.get("evaluatedAt").asText());
        assertEquals(1,page.get("total").asLong()); assertEquals(List.of(id(row)),ids(page));
        assertEquals("OPEN",page.get("items").get(0).get("registrationStatus").asText());
        org.mockito.Mockito.verify(clock,org.mockito.Mockito.times(1)).instant();
    }
    @Test void draftsAndPendingRevisionsNeverAppearInSearch() throws Exception {
        String token=tag(); var draft=create(token,value -> {});
        assertEquals(0,list("q",token).get("total").asLong()); action(draft,"submit");
        assertEquals(0,list("q",token).get("total").asLong());
    }
    @Test void searchesUseOldApprovedFieldsWhileNewDraftIsPrivateThenHideOnSubmission() throws Exception {
        String oldTitle=tag(),newTitle=tag(); var row=publish(oldTitle); var revision=action(row,"revisions");
        var value=content(newTitle); value.put("categoryCode","ARTS");
        revision=ok(owner.send("PUT",DRAFTS+"/"+id(row),Map.of("expectedVersion",revision.get("version").asLong(),"content",value),true));
        assertEquals(List.of(id(row)),ids(list("q",oldTitle,"categoryCode","TECHNOLOGY")));
        assertEquals(0,list("q",newTitle).get("total").asLong()); assertEquals(0,list("q",oldTitle,"categoryCode","ARTS").get("total").asLong());
        action(revision,"submit"); assertEquals(0,list("q",oldTitle).get("total").asLong()); assertEquals(0,list("q",newTitle).get("total").asLong());
    }
    @Test void publicProjectionIncludesWindowDataWithoutPersonalFavoriteOrPrivateWorkflowFields() throws Exception {
        String token=tag(); var row=publish(token); var user=account(); favorite(user,row);
        var item=list("q",token).get("items").get(0); assertEquals("TEAM",item.get("entryMode").asText());
        assertEquals("ONLINE",item.get("locationMode").asText()); assertEquals("OPEN",item.get("registrationStatus").asText());
        assertEquals(NOW.minusSeconds(3600).toString(),item.get("registrationOpensAt").asText());
        for (String field:List.of("ownerUserId","userId","favorited","reviewNote","submittedBy","events","task")) assertFalse(item.has(field),field);
    }
    @Test void favoritesRequireAuthenticationAndCsrfForBothWriteMethods() throws Exception {
        var row=publish(tag()); var anonymous=new Browser(); anonymous.csrf();
        assertEquals(401,anonymous.send("GET",FAVORITES,null,false).statusCode());
        assertEquals(401,anonymous.send("GET",FAVORITES+"/"+id(row),null,false).statusCode());
        assertEquals(401,anonymous.send("PUT",FAVORITES+"/"+id(row),null,true).statusCode());
        assertEquals(401,anonymous.send("DELETE",FAVORITES+"/"+id(row),null,true).statusCode());
        var user=account(); for (String method:List.of("PUT","DELETE")) assertEquals(403,user.send(method,FAVORITES+"/"+id(row),null,false).statusCode());
        assertEquals(0,favoriteCount(user,row));
    }
    @Test void forgedFavoriteBodiesCannotChooseAnOperatorOrElevateRoles() throws Exception {
        var row=publish(tag()); var user=account(); var other=account();
        for (String method:List.of("PUT","DELETE")) for (Object body:List.of(Map.of("userId",other.userId),Map.of("roles",List.of("ADMIN"))))
            assertEquals(400,user.send(method,FAVORITES+"/"+id(row),body,true).statusCode());
        assertEquals(0,favoriteCount(user,row)); assertEquals(0,favoriteCount(other,row));
    }
    @Test void privateUnsubmittedAndPendingScopesCannotBeFavoritedEvenByTheirOwner() throws Exception {
        var draft=create(tag(),value -> {}); var user=account();
        for (Browser actor:List.of(owner,user)) for (String method:List.of("GET","PUT"))
            assertEquals(404,actor.send(method,FAVORITES+"/"+id(draft),null,true).statusCode());
        var pending=action(draft,"submit"); assertEquals(404,user.send("PUT",FAVORITES+"/"+id(pending),null,true).statusCode());
        assertEquals(0,favoriteCount(user,draft));
    }
    @Test void favoritesArePrivateToTheCurrentSessionIncludingAdministrators() throws Exception {
        var row=publish(tag()); var first=account(); var second=account("ADMIN"); favorite(first,row);
        assertEquals(1,favorites(first).get("total").asLong()); assertEquals(0,favorites(second).get("total").asLong());
        assertTrue(ok(first.send("GET",FAVORITES+"/"+id(row),null,false)).get("favorited").asBoolean());
        assertFalse(ok(second.send("GET",FAVORITES+"/"+id(row),null,false)).get("favorited").asBoolean());
        ok(second.send("DELETE",FAVORITES+"/"+id(row),null,true)); assertEquals(1,favoriteCount(first,row));
    }
    @Test void repeatedFavoriteIsIdempotentAndPreservesTheOriginalSavedTime() throws Exception {
        var row=publish(tag()); var user=account(); assertTrue(favorite(user,row).get("favorited").asBoolean());
        var saved=favorites(user).get("items").get(0).get("favoritedAt"); favorite(user,row);
        assertEquals(1,favoriteCount(user,row)); assertEquals(saved,favorites(user).get("items").get(0).get("favoritedAt"));
    }
    @Test void cancellationIsIdempotentAndDoesNotRevealNonexistentScopes() throws Exception {
        var row=publish(tag()); var user=account(); favorite(user,row);
        for (int i=0;i<2;i++) assertFalse(ok(user.send("DELETE",FAVORITES+"/"+id(row),null,true)).get("favorited").asBoolean());
        assertFalse(ok(user.send("DELETE",FAVORITES+"/9223372036854775807",null,true)).get("favorited").asBoolean());
        assertEquals(0,favorites(user).get("total").asLong());
    }
    @Test void favoriteListPaginationCountsOnlyTheCurrentUsersEntries() throws Exception {
        var user=account(); var other=account(); var first=publish(tag()); var second=publish(tag()); var third=publish(tag());
        favorite(user,first); favorite(user,second); favorite(user,third); favorite(other,first);
        var page=ok(user.send("GET",FAVORITES+"?page=1&size=2",null,false)); assertEquals(2,page.get("items").size()); assertEquals(3,page.get("total").asLong());
        var next=ok(user.send("GET",FAVORITES+"?page=2&size=2",null,false)); assertEquals(1,next.get("items").size()); assertEquals(3,next.get("total").asLong());
        var all=new HashSet<>(ids(page)); all.addAll(ids(next)); assertEquals(Set.of(id(first),id(second),id(third)),all);
        assertEquals(1,favorites(other).get("total").asLong()); assertEquals(NOW.toString(),page.get("evaluatedAt").asText());
    }
    @Test void suspendedFavoriteKeepsOnlyACancellablePlaceholderWithoutOldOrNewText() throws Exception {
        String title=tag(); var row=publish(title); var user=account(); favorite(user,row);
        var draft=action(row,"revisions"); action(draft,"submit");
        var list=favorites(user); var item=list.get("items").get(0); assertEquals(id(row),id(item)); assertFalse(item.get("available").asBoolean());
        assertTrue(item.get("competition").isNull()); assertFalse(list.toString().contains(title));
        assertEquals(404,user.send("GET",FAVORITES+"/"+id(row),null,false).statusCode());
        assertEquals(404,user.send("PUT",FAVORITES+"/"+id(row),null,true).statusCode());
        ok(user.send("DELETE",FAVORITES+"/"+id(row),null,true)); assertEquals(0,favorites(user).get("total").asLong());
    }
    @Test void reapprovedFavoriteShowsOnlyTheNewApprovedVersionWithoutReadding() throws Exception {
        String before=tag(),after=tag(); var row=publish(before); var user=account(); favorite(user,row);
        var draft=action(row,"revisions"); var value=content(after);
        draft=ok(owner.send("PUT",DRAFTS+"/"+id(row),Map.of("expectedVersion",draft.get("version").asLong(),"content",value),true));
        approve(action(draft,"submit")); var item=favorites(user).get("items").get(0);
        assertTrue(item.get("available").asBoolean()); assertEquals(2,item.get("competition").get("revisionNo").asInt());
        assertTrue(item.get("competition").get("title").asText().contains(after)); assertFalse(item.toString().contains(before)); assertEquals(1,favoriteCount(user,row));
    }
    @Test void archivedFavoritesNeverReturnTheirFormerPublicContent() throws Exception {
        String title=tag(); var row=publish(title); var user=account(); favorite(user,row);
        jdbc.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",Long.parseLong(id(row)));
        var item=favorites(user).get("items").get(0); assertFalse(item.get("available").asBoolean()); assertTrue(item.get("competition").isNull());
        assertFalse(favorites(user).toString().contains(title)); assertEquals(0,list("q",title).get("total").asLong());
    }
    @Test void simultaneousFavoriteRequestsCreateOneRelationAndReturnSuccess() throws Exception {
        var row=publish(tag()); var user=account(); var second=session(user); var gate=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var left=workers.submit(() -> {gate.await();return user.send("PUT",FAVORITES+"/"+id(row),null,true);});
            var right=workers.submit(() -> {gate.await();return second.send("PUT",FAVORITES+"/"+id(row),null,true);});
            assertTrue(ok(left.get(45,TimeUnit.SECONDS)).get("favorited").asBoolean()); assertTrue(ok(right.get(45,TimeUnit.SECONDS)).get("favorited").asBoolean());
            assertEquals(1,favoriteCount(user,row));
        } finally { workers.shutdownNow(); }
    }
    @Test void simultaneousFavoriteAndCancellationNeverDuplicateARelation() throws Exception {
        var row=publish(tag()); var user=account(); var second=session(user); favorite(user,row); var gate=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var left=workers.submit(() -> {gate.await();return user.send("PUT",FAVORITES+"/"+id(row),null,true);});
            var right=workers.submit(() -> {gate.await();return second.send("DELETE",FAVORITES+"/"+id(row),null,true);});
            ok(left.get(45,TimeUnit.SECONDS)); ok(right.get(45,TimeUnit.SECONDS));
            int count=favoriteCount(user,row); assertTrue(count==0 || count==1);
            assertEquals(count==1,ok(user.send("GET",FAVORITES+"/"+id(row),null,false)).get("favorited").asBoolean());
            assertEquals(count,favorites(user).get("total").asLong());
        } finally { workers.shutdownNow(); }
    }
    @Test void favoriteRacingReReviewSubmissionCannotLeakContentAfterSuspensionCommits() throws Exception {
        String title=tag(); var row=publish(title); var user=account(); var draft=action(row,"revisions");
        var gate=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var favorite=workers.submit(() -> {gate.await();return user.send("PUT",FAVORITES+"/"+id(row),null,true);});
            var submit=workers.submit(() -> {gate.await();return owner.send("POST",DRAFTS+"/"+id(row)+"/submit",expected(draft),true,UUID.randomUUID().toString());});
            var result=favorite.get(45,TimeUnit.SECONDS); assertTrue(Set.of(200,404).contains(result.statusCode()),result.body()); ok(submit.get(45,TimeUnit.SECONDS));
            assertEquals(0,list("q",title).get("total").asLong());
            var saved=favorites(user); assertFalse(saved.toString().contains(title));
            if (result.statusCode()==200) {assertEquals(1,saved.get("total").asLong());assertTrue(saved.get("items").get(0).get("competition").isNull());}
            else assertEquals(0,saved.get("total").asLong());
        } finally { workers.shutdownNow(); }
    }
    @Test void favoriteDatabaseKeysEnforceUniquenessAndReferences() throws Exception {
        var row=publish(tag()); var user=account(); favorite(user,row); long scope=Long.parseLong(id(row));
        assertThrows(DataAccessException.class,() -> jdbc.update("INSERT INTO competition_favorites(user_id,scope_id) VALUES(?,?)",user.userId,scope));
        assertThrows(DataAccessException.class,() -> jdbc.update("INSERT INTO competition_favorites(user_id,scope_id) VALUES(?,?)",user.userId,Long.MAX_VALUE));
        assertThrows(DataAccessException.class,() -> jdbc.update("INSERT INTO competition_favorites(user_id,scope_id) VALUES(?,?)",Long.MAX_VALUE,scope));
        assertEquals(1,favoriteCount(user,row));
    }
    @Test void malformedFavoriteIdsAndPaginationReturnBadRequestsWithoutWrites() throws Exception {
        var user=account(); for (String value:List.of("0","-1","1.5","9223372036854775808","text")) for (String method:List.of("GET","PUT","DELETE"))
            assertEquals(400,user.send(method,FAVORITES+"/"+value,null,true).statusCode(),method+" "+value);
        for (String query:List.of("?page=0","?size=51","?size=0","?page=x")) assertEquals(400,user.send("GET",FAVORITES+query,null,false).statusCode());
        assertEquals(0,favorites(user).get("total").asLong());
    }
}
