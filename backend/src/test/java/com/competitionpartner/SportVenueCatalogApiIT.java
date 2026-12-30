package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.SportVenueDtos.NameUpdate;
import com.competitionpartner.modules.matching.mapper.SportVenueMapper;
import com.competitionpartner.modules.matching.service.SportVenueService;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;

/** Only synthetic accounts/labels in the dedicated, fresh MySQL instance. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.auth-rate-limit.registrations-per-minute=1000", "app.auth-rate-limit.logins-per-minute=1000",
    "app.sport-venues.reads-per-minute=1000", "app.sport-venues.writes-per-minute=1000",
    "app.city-catalog.reads-per-minute=1000", "app.city-catalog.writes-per-minute=1000"
})
class SportVenueCatalogApiIT {
    static final String PASSWORD = "Synthetic-venue-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired SportVenueService service;
    @MockitoSpyBean SportVenueMapper mapper;
    final ObjectMapper json = new ObjectMapper();
    final List<Long> users = new ArrayList<>(), parents = new ArrayList<>();

    @BeforeEach void isolated() {
        assertEquals("competition_partner_test", db.queryForObject("SELECT DATABASE()", String.class));
        assertTrue(db.queryForObject("SELECT VERSION()", String.class).startsWith("8."));
    }
    @AfterEach void cleanup() {
        for (long city : parents) {
            db.update("DELETE FROM matching_sport_venue_events WHERE city_id=?", city);
            db.update("DELETE FROM matching_sport_venues WHERE city_id=?", city);
            db.update("DELETE FROM matching_city_events WHERE city_id=?", city);
            db.update("DELETE FROM matching_cities WHERE id=?", city);
        }
        for (long user : users) {
            db.update("DELETE FROM user_roles WHERE user_id=?", user);
            db.update("DELETE FROM user_profiles WHERE user_id=?", user);
            db.update("DELETE FROM users WHERE id=?", user);
        }
    }
    final class Client {
        final HttpClient http = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        String csrf; long user;
        HttpResponse<String> send(String method, String path, Object body, boolean token) throws Exception {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
                    .timeout(Duration.ofSeconds(20));
            if (token && csrf != null) request.header("X-CSRF-TOKEN", csrf);
            if (body != null) request.header("Content-Type", "application/json");
            return http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
        void token() throws Exception { csrf = data(send("GET", "/auth/csrf", null, false)).get("token").asText(); }
    }
    Client account(String... roles) throws Exception {
        var c = new Client(); c.token();
        String email = "city-venue-" + UUID.randomUUID() + "@example.invalid";
        var registered = c.send("POST", "/auth/register", Map.of("email", email, "password", PASSWORD,
                "nickname", "合成场地测试", "ageBand", "ADULT"), true);
        assertEquals(201, registered.statusCode(), registered.body());
        c.user = json.readTree(registered.body()).get("data").get("id").asLong(); users.add(c.user);
        for (String role : roles) db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)", c.user, role);
        data(c.send("POST", "/auth/login", Map.of("email", email, "password", PASSWORD), true));
        c.token(); return c;
    }
    long city() {
        String name = "合成城_" + UUID.randomUUID();
        db.update("INSERT INTO matching_cities(region_name,city_name,enabled,version,created_at,updated_at) VALUES('合成区域非正式词典',?,TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))", name);
        long id = db.queryForObject("SELECT id FROM matching_cities WHERE city_name=?", Long.class, name);
        parents.add(id); return id;
    }
    @Test void unicodeSearchReturnsActualMatchesAndEmptyPage() throws Exception {
        var a=account("ADMIN");long city=city();var p=create(a,city,"UNICODE_ROLE");long id=p.get("id").asLong();
        data(a.send("PUT",admin(city)+"/"+id+"/name",rename(1,"中文场地甲Ω_%"),true));
        data(a.send("PUT",admin(city)+"/"+id+"/state",state(2,true),true));
        for(String q:List.of("中文场地甲","Ω","_%")){
            String suffix="?keyword="+URLEncoder.encode(q,java.nio.charset.StandardCharsets.UTF_8);
            for(String path:List.of(available(city),admin(city))){
                var page=data(a.send("GET",path+suffix,null,false));
                assertEquals(1,page.get("total").asInt());assertEquals(id,page.get("items").get(0).get("id").asLong());
            }
        }
        for(String q:List.of("缺失Ω漢字","unicode_role")){
            var page=data(a.send("GET",available(city)+"?keyword="+URLEncoder.encode(q,java.nio.charset.StandardCharsets.UTF_8),null,false));
            assertEquals(0,page.get("total").asInt());assertEquals(0,page.get("items").size());
        }
    }
    String admin(long city) { return "/admin/matching-cities/" + city + "/venues"; }
    String available(long city) { return "/matching-cities/" + city + "/venues"; }
    Map<String, Object> createBody(String code) { return Map.of("code", code, "name", "合成场地", "reason", "自动化非正式场地资料"); }
    Map<String, Object> state(long version, boolean enabled) { return Map.of("expectedVersion", version, "enabled", enabled, "reason", "合成状态核对"); }
    Map<String, Object> rename(long version, String name) { return Map.of("expectedVersion", version, "name", name, "reason", "合成改名核对"); }
    JsonNode data(HttpResponse<String> response) {
        assertTrue(response.statusCode() == 200 || response.statusCode() == 201, response.body());
        return json.readTree(response.body()).get("data");
    }
    JsonNode create(Client c, long city, String code) throws Exception {
        var r = c.send("POST", admin(city), createBody(code), true);
        assertEquals(201, r.statusCode(), r.body()); return data(r);
    }
    Set<String> fields(JsonNode node) { var fields = new HashSet<String>(); node.properties().forEach(e -> fields.add(e.getKey())); return fields; }
    long events(long id) { return db.queryForObject("SELECT COUNT(*) FROM matching_sport_venue_events WHERE venue_id=?", Long.class, id); }

    @Test void lifecycleKeepsPermanentCodesWithinEachCity() throws Exception {
        var a = account("ADMIN"); long city = city(), other = city();
        var p = create(a, city, "SYNTH_POSITION"); long id = p.get("id").asLong();
        assertFalse(p.get("enabled").asBoolean()); assertEquals(Long.toString(city), p.get("cityId").asText());
        assertEquals(0, data(new Client().send("GET", available(city), null, false)).get("total").asInt());
        data(a.send("PUT", admin(city) + "/" + id + "/state", state(1, true), true));
        var renamed = data(a.send("PUT", admin(city) + "/" + id + "/name", rename(2, "合成新场地"), true));
        assertEquals(p.get("code"), renamed.get("code")); assertEquals(p.get("id"), renamed.get("id"));
        var selected = data(new Client().send("GET", available(city), null, false)).get("items").get(0);
        assertEquals(Set.of("id", "code", "name"), fields(selected));
        data(a.send("PUT", admin(city) + "/" + id + "/state", state(3, false), true));
        assertEquals(409, a.send("POST", admin(city), createBody("SYNTH_POSITION"), true).statusCode());
        assertNotEquals(id, create(a, other, "SYNTH_POSITION").get("id").asLong());
        assertEquals(List.of("CREATED", "ENABLED", "RENAMED", "DISABLED"), db.queryForList(
                "SELECT action FROM matching_sport_venue_events WHERE venue_id=? ORDER BY version", String.class, id));
        assertEquals(List.of("合成场地", "合成场地", "合成新场地", "合成新场地"), db.queryForList(
                "SELECT name_snapshot FROM matching_sport_venue_events WHERE venue_id=? ORDER BY version", String.class, id));
    }

    @Test void parentStopAndRestoreNeverRewriteVenueState() throws Exception {
        var a = account("ADMIN"); long city = city(), id = create(a, city, "SYNTH_POSITION").get("id").asLong();
        data(a.send("PUT", admin(city) + "/" + id + "/state", state(1, true), true));
        data(a.send("PUT", "/admin/matching-cities/" + city + "/state", state(1, false), true));
        var guest = new Client(); var hidden = guest.send("GET", available(city), null, false);
        assertEquals(404, hidden.statusCode());
        assertEquals(json.readTree(hidden.body()).get("message"), json.readTree(guest.send("GET", available(Long.MAX_VALUE), null, false).body()).get("message"));
        var list = data(a.send("GET", admin(city), null, true));
        assertTrue(list.get("items").get(0).get("enabled").asBoolean());
        assertEquals(2, list.get("items").get(0).get("version").asLong());
        data(a.send("PUT", admin(city) + "/" + id + "/name", rename(2, "停用父项下维护的合成场地"), true));
        create(a, city, "SYNTH_INACTIVE");
        data(a.send("PUT", "/admin/matching-cities/" + city + "/state", state(2, true), true));
        list = data(guest.send("GET", available(city), null, false));
        assertEquals(1, list.get("total").asInt()); assertEquals(Long.toString(id), list.get("items").get(0).get("id").asText());
        assertEquals(3, events(id));
    }

    @Test void guestUserModeratorCsrfAndForgedIdentityAreRejected() throws Exception {
        var a = account("ADMIN"); long city = city(), id = create(a, city, "SYNTH_POSITION").get("id").asLong();
        var guest = new Client(); guest.token();
        assertEquals(401, guest.send("GET", admin(city), null, false).statusCode());
        var user = account(); var moderator = account("MODERATOR");
        assertEquals(403, user.send("GET", admin(city), null, false).statusCode());
        assertEquals(403, moderator.send("POST", admin(city), createBody("SYNTH_DENIED"), true).statusCode());
        assertEquals(403, a.send("PUT", admin(city) + "/" + id + "/state", state(1, true), false).statusCode());
        assertThrows(ApiException.class, () -> service.rename(user.user, city, id, new NameUpdate(1L, "合成", "越权不能通过")));
        var forged = new HashMap<>(createBody("SYNTH_FORGED")); forged.put("actorId", a.user); forged.put("role", "ADMIN");
        assertEquals(400, a.send("POST", admin(city), forged, true).statusCode());
        assertEquals(1, events(id));
    }

    @Test void strictBodiesVersionsQueriesAndIdsHaveNoSideEffects() throws Exception {
        var a = account("ADMIN"); long city = city(), id = create(a, city, "SYNTH_POSITION").get("id").asLong();
        for (String code : List.of("lower", "X", "含中文", "A-B", "A".repeat(41)))
            assertEquals(400, a.send("POST", admin(city), createBody(code), true).statusCode());
        for (Object version : List.of("1", 1.1, 0, -1))
            assertEquals(400, a.send("PUT", admin(city) + "/" + id + "/state", Map.of("expectedVersion", version, "enabled", true, "reason", "合成"), true).statusCode());
        assertEquals(400, a.send("PUT", admin(city) + "/" + id + "/state", Map.of("expectedVersion", 1, "enabled", "true", "reason", "合成"), true).statusCode());
        for (String name : List.of(" ", "x\u200by", "x\ny", "名".repeat(61)))
            assertEquals(400, a.send("PUT", admin(city) + "/" + id + "/name", rename(1, name), true).statusCode());
        for (String q : List.of("page=0", "size=51", "page=1&page=2", "keyword=a&keyword=b", "role=ADMIN"))
            assertEquals(400, a.send("GET", available(city) + "?" + q, null, false).statusCode());
        for (String idValue : List.of("0", "-1", "1.5", "9223372036854775808"))
            assertEquals(400, a.send("GET", "/matching-cities/" + idValue + "/venues", null, false).statusCode());
        assertEquals(400, a.send("POST", admin(city) + "?actorId=" + a.user, createBody("SYNTH_EXTRA"), true).statusCode());
        assertEquals(1, events(id));
        assertEquals(1, db.queryForObject("SELECT version FROM matching_sport_venues WHERE id=?", Long.class, id));
    }

    @Test void parentAndCodeCannotBeChangedOrDeleted() throws Exception {
        var a = account("ADMIN"); long city = city(), other = city();
        long id = create(a, city, "SYNTH_POSITION").get("id").asLong();
        assertEquals(404, a.send("PUT", admin(other) + "/" + id + "/name", rename(1, "跨城市伪造"), true).statusCode());
        var body = new HashMap<>(rename(1, "合成")); body.put("cityId", other); body.put("code", "SYNTH_NEW");
        assertEquals(400, a.send("PUT", admin(city) + "/" + id + "/name", body, true).statusCode());
        assertEquals(404, a.send("DELETE", admin(city) + "/" + id, null, true).statusCode());
        assertEquals(city, db.queryForObject("SELECT city_id FROM matching_sport_venues WHERE id=?", Long.class, id));
        assertEquals(0, data(a.send("GET", admin(other), null, true)).get("total").asInt());
    }

    @Test void stablePaginationAndLiteralSearchDoNotExposeOtherCities() throws Exception {
        var a = account("ADMIN"); long city = city(), other = city();
        for (int i = 0; i < 23; i++) create(a, city, "SYNTH_" + String.format(Locale.ROOT, "%02d", i));
        create(a, other, "SYNTH_00");
        var first = data(a.send("GET", admin(city) + "?size=20", null, true));
        var last = data(a.send("GET", admin(city) + "?page=2&size=20", null, true));
        assertEquals(23, first.get("total").asInt()); assertEquals(20, first.get("items").size()); assertEquals(3, last.get("items").size());
        var ids = new HashSet<String>(); for (var row : first.get("items")) ids.add(row.get("id").asText());
        for (var row : last.get("items")) assertTrue(ids.add(row.get("id").asText()));
        assertEquals("SYNTH_00", first.get("items").get(0).get("code").asText());
        assertEquals(1, data(a.send("GET", admin(city) + "?keyword=SYNTH_00", null, true)).get("total").asInt());
        assertEquals(0, data(a.send("GET", admin(city) + "?keyword=%27%20OR%201%3D1%20--", null, true)).get("total").asInt());
    }

    @Test void concurrentEditsHaveOneWinnerAndOneAudit() throws Exception {
        var a = account("ADMIN"); var b = account("ADMIN"); long city = city(), id = create(a, city, "SYNTH_POSITION").get("id").asLong();
        var pool = Executors.newFixedThreadPool(2); var go = new CountDownLatch(1);
        try {
            var x = pool.submit(() -> { go.await(); return a.send("PUT", admin(city) + "/" + id + "/state", state(1, true), true).statusCode(); });
            var y = pool.submit(() -> { go.await(); return b.send("PUT", admin(city) + "/" + id + "/name", rename(1, "合成并发"), true).statusCode(); });
            go.countDown(); var codes = new ArrayList<>(List.of(x.get(30, TimeUnit.SECONDS), y.get(30, TimeUnit.SECONDS))); Collections.sort(codes);
            assertEquals(List.of(200, 409), codes);
        } finally { pool.shutdownNow(); }
        assertEquals(2, events(id));
    }

    @Test void concurrentCreatesRespectTheDatabaseUniqueKey() throws Exception {
        var a = account("ADMIN"); var b = account("ADMIN"); long city = city();
        var pool = Executors.newFixedThreadPool(2); var go = new CountDownLatch(1);
        try {
            var x = pool.submit(() -> { go.await(); return a.send("POST", admin(city), createBody("SYNTH_RACE"), true).statusCode(); });
            var y = pool.submit(() -> { go.await(); return b.send("POST", admin(city), createBody("SYNTH_RACE"), true).statusCode(); });
            go.countDown(); var codes = new ArrayList<>(List.of(x.get(30, TimeUnit.SECONDS), y.get(30, TimeUnit.SECONDS))); Collections.sort(codes);
            assertEquals(List.of(201, 409), codes);
        } finally { pool.shutdownNow(); }
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM matching_sport_venues WHERE city_id=?", Long.class, city));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM matching_sport_venue_events WHERE city_id=?", Long.class, city));
    }

    @Test void anActualMysqlAuditConstraintFailureRollsBackTheMutation() throws Exception {
        var a = account("ADMIN"); long city = city(), id = create(a, city, "SYNTH_POSITION").get("id").asLong();
        // Replace only the audit insert with a real invalid FK insert; the main UPDATE already ran.
        doAnswer(call -> {
            SportVenueMapper.Row row = call.getArgument(0);
            return db.update("INSERT INTO matching_sport_venue_events(venue_id,city_id,version,actor_id,action,name_snapshot,reason,created_at) "
                    + "VALUES(?,?,?,-1,'RENAMED',?,'合成外键故障',UTC_TIMESTAMP(6))", row.id, row.cityId, row.version, row.name);
        }).when(mapper).event(any(), anyLong(), anyString(), anyString(), any());
        assertThrows(DataIntegrityViolationException.class,
                () -> service.rename(a.user, city, id, new NameUpdate(1L, "不能保存的新名", "合成回滚")));
        assertEquals("合成场地", db.queryForObject("SELECT name FROM matching_sport_venues WHERE id=?", String.class, id));
        assertEquals(1, db.queryForObject("SELECT version FROM matching_sport_venues WHERE id=?", Long.class, id));
        assertEquals(1, events(id));
    }

    @Test void mysqlForeignKeysAndUniqueConstraintsProtectHistory() throws Exception {
        var a = account("ADMIN"); long city = city(), other = city(), id = create(a, city, "SYNTH_POSITION").get("id").asLong();
        assertThrows(DataIntegrityViolationException.class, () -> db.update("DELETE FROM matching_sport_venues WHERE id=?", id));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("DELETE FROM matching_cities WHERE id=?", city));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("INSERT INTO matching_sport_venue_events(venue_id,city_id,version,actor_id,action,name_snapshot,reason,created_at) VALUES(?,?,2,?,'RENAMED','合成','跨城市错误',UTC_TIMESTAMP(6))", id, other, a.user));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("INSERT INTO matching_sport_venues(city_id,code,name,enabled,version,created_at,updated_at) VALUES(?,'SYNTH_POSITION','重复',FALSE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))", city));
        assertEquals(1, events(id));
    }

    @Test void exhaustedVersionsAndRevokedRolesCannotWrite() throws Exception {
        var a = account("ADMIN"); long city = city(), id = create(a, city, "SYNTH_POSITION").get("id").asLong();
        db.update("UPDATE matching_sport_venues SET version=? WHERE id=?", Long.MAX_VALUE, id);
        assertEquals(409, a.send("PUT", admin(city) + "/" + id + "/state", state(Long.MAX_VALUE, true), true).statusCode());
        db.update("DELETE FROM user_roles WHERE user_id=? AND role='ADMIN'", a.user);
        assertEquals(401, a.send("GET", admin(city), null, false).statusCode());
        assertEquals(200, a.send("GET", available(city), null, false).statusCode());
        assertThrows(ApiException.class, () -> service.rename(a.user, city, id, new NameUpdate(Long.MAX_VALUE, "不能改", "角色已撤销")));
        assertEquals(1, events(id));
    }

    @Test void openApiUsesDistinctMinimalSchemasAndStringIdentifiers() throws Exception {
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/v3/api-docs")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        var spec = json.readTree(response.body());
        assertTrue(spec.get("paths").get("/api/v1/matching-cities/{city}/venues").has("get"));
        assertTrue(spec.get("paths").get("/api/v1/admin/matching-cities/{city}/venues/{venue}/name").has("put"));
        var schemas = spec.get("components").get("schemas");
        var publicFields = schemas.get("SportVenuePublicVenue").get("properties");
        assertEquals(Set.of("id", "code", "name"), fields(publicFields));
        assertEquals("string", publicFields.get("id").get("type").asText());
        assertEquals("string", schemas.get("SportVenueAdminVenue").get("properties").get("cityId").get("type").asText());
    }

    @Test void disabledAdminCannotReadOrMutatePrivateManagement() throws Exception {
        var a=account("ADMIN");long city=city(), id=create(a,city,"SYNTH_DISABLED").get("id").asLong();
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",a.user);
        assertEquals(401,a.send("GET",admin(city),null,false).statusCode());
        assertEquals(401,a.send("PUT",admin(city)+"/"+id+"/state",state(1,true),true).statusCode());
        assertThrows(ApiException.class,()->service.rename(a.user,city,id,new NameUpdate(1L,"不能保存","停用账号")));
        assertEquals(1,events(id));
    }

    @Test void mysqlChecksRejectInvalidStateVersionAndAuditAction() throws Exception {
        var a=account("ADMIN");long city=city(), id=create(a,city,"SYNTH_CHECKS").get("id").asLong();
        var versionFailure=assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE matching_sport_venues SET version=0 WHERE id=?",id));
        var stateFailure=assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE matching_sport_venues SET enabled=2 WHERE id=?",id));
        var actionFailure=assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO matching_sport_venue_events(venue_id,city_id,version,actor_id,action,name_snapshot,reason,created_at) VALUES(?,?,2,?,'UNKNOWN','合成','非法动作',UTC_TIMESTAMP(6))",id,city,a.user));
        for(var failure:List.of(versionFailure,stateFailure,actionFailure)){
            var sql=assertInstanceOf(java.sql.SQLException.class,failure.getMostSpecificCause());
            assertEquals(3819,sql.getErrorCode());
        }
        assertEquals(1,events(id));
        assertEquals(1,db.queryForObject("SELECT version FROM matching_sport_venues WHERE id=?",Long.class,id));
    }
}
