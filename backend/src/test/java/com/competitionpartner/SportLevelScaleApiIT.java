package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.StateUpdate;
import com.competitionpartner.modules.matching.mapper.SportLevelScaleMapper;
import com.competitionpartner.modules.matching.service.SportLevelScaleService;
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
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;

/** Only synthetic accounts/labels in the dedicated, fresh MySQL instance. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.auth-rate-limit.registrations-per-minute=1000", "app.auth-rate-limit.logins-per-minute=1000",
    "app.sport-level-scales.reads-per-minute=1000", "app.sport-level-scales.writes-per-minute=1000",
    "app.sport-catalog.reads-per-minute=1000", "app.sport-catalog.writes-per-minute=1000"
})
class SportLevelScaleApiIT {
    static final String PASSWORD = "Synthetic-level-scale-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired SportLevelScaleService service;
    @MockitoSpyBean SportLevelScaleMapper mapper;
    final ObjectMapper json = new ObjectMapper();
    final List<Long> users = new ArrayList<>(), parents = new ArrayList<>();

    @BeforeEach void isolated() {
        assertEquals(13316, db.queryForObject("SELECT @@port", Integer.class));
        assertEquals("competition_partner_test", db.queryForObject("SELECT DATABASE()", String.class));
        assertTrue(db.queryForObject("SELECT VERSION()", String.class).startsWith("8."));
    }
    @AfterEach void cleanup() {
        for (long sport : parents) {
            db.update("DELETE FROM matching_sport_level_scale_events WHERE sport_id=?", sport);
            db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id IN (SELECT id FROM matching_sport_level_scales WHERE sport_id=?)", sport);
            db.update("DELETE FROM matching_sport_level_scales WHERE sport_id=?", sport);

            db.update("DELETE FROM matching_sport_events WHERE sport_id=?", sport);
            db.update("DELETE FROM matching_sports WHERE id=?", sport);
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
        String email = "sport-scale-" + UUID.randomUUID() + "@example.invalid";
        var registered = c.send("POST", "/auth/register", Map.of("email", email, "password", PASSWORD,
                "nickname", "合成量表测试", "ageBand", "ADULT"), true);
        assertEquals(201, registered.statusCode(), registered.body());
        c.user = json.readTree(registered.body()).get("data").get("id").asLong(); users.add(c.user);
        for (String role : roles) db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)", c.user, role);
        data(c.send("POST", "/auth/login", Map.of("email", email, "password", PASSWORD), true));
        c.token(); return c;
    }
    long sport() {
        String code = "S_" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        db.update("INSERT INTO matching_sports(code,name,enabled,version,created_at,updated_at) "
                + "VALUES(?,'合成运动非正式词典',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))", code);
        long id = db.queryForObject("SELECT id FROM matching_sports WHERE code=?", Long.class, code);
        parents.add(id); return id;
    }

    String route(long sport) { return "/admin/matching-sports/" + sport + "/level-scales"; }
    Map<String, Object> body(String code) {
        return Map.of("code", code, "name", "合成水平量表Ω_%", "reason", "自动化非正式量表",
                "levels", List.of(Map.of("code", "LEVEL_B", "name", "合成乙"), Map.of("code", "LEVEL_A", "name", "合成甲")));
    }
    Map<String, Object> state(long version, boolean enabled) {
        return Map.of("expectedVersion", version, "enabled", enabled, "reason", "合成启停核对");
    }
    JsonNode data(HttpResponse<String> response) {
        assertTrue(response.statusCode() == 200 || response.statusCode() == 201, response.body());
        return json.readTree(response.body()).get("data");
    }
    JsonNode create(Client c, long sport, String code) throws Exception {
        var r = c.send("POST", route(sport), body(code), true);
        assertEquals(201, r.statusCode(), r.body()); return data(r);
    }
    JsonNode set(Client c, long sport, long id, long version, boolean enabled) throws Exception {
        return data(c.send("PUT", route(sport) + "/" + id + "/state", state(version, enabled), true));
    }
    Set<String> fields(JsonNode node) { var f = new HashSet<String>(); node.properties().forEach(e -> f.add(e.getKey())); return f; }
    long count(String table, long sport) { return db.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE sport_id=?", Long.class, sport); }
    long events(long id) { return db.queryForObject("SELECT COUNT(*) FROM matching_sport_level_scale_events WHERE scale_id=?", Long.class, id); }

    @Test void createsImmutableOrderedDefinitionWithDisabledDefault() throws Exception {
        var a = account("ADMIN"); long sport = sport(); var scale = create(a, sport, "SYNTH_V1");
        assertFalse(scale.get("enabled").asBoolean()); assertEquals(1, scale.get("version").asLong());
        assertEquals(Long.toString(sport), scale.get("sportId").asText()); assertEquals(2, scale.get("levelCount").asInt());
        assertEquals("LEVEL_B", scale.get("levels").get(0).get("code").asText());
        assertEquals(0, scale.get("levels").get(0).get("index").asInt());
        assertEquals("LEVEL_A", scale.get("levels").get(1).get("code").asText());
        assertEquals(1, scale.get("levels").get(1).get("index").asInt());
        assertEquals(Set.of("index", "code", "name"), fields(scale.get("levels").get(0)));
        var reread = data(a.send("GET", route(sport) + "/" + scale.get("id").asText(), null, false));
        assertEquals(scale, reread); assertEquals(1, events(scale.get("id").asLong()));
        var list = data(a.send("GET", route(sport), null, false)).get("items").get(0);
        assertEquals(Set.of("id", "sportId", "code", "name", "levelCount", "enabled", "version"), fields(list));
    }

    @Test void explicitReplacementKeepsOldDefinitionAndPermanentCodes() throws Exception {
        var a = account("ADMIN"); long sport = sport();
        var old = create(a, sport, "SYNTH_V1"); long id = old.get("id").asLong();
        long newer = create(a, sport, "SYNTH_V2").get("id").asLong();
        set(a, sport, id, 1, true);
        var blocked = a.send("PUT", route(sport) + "/" + newer + "/state", state(1, true), true);
        assertEquals(409, blocked.statusCode()); assertEquals("SPORT_LEVEL_SCALE_ACTIVE", json.readTree(blocked.body()).get("code").asText());
        assertEquals(1, events(newer)); set(a, sport, id, 2, false); set(a, sport, newer, 1, true);
        var historic = data(a.send("GET", route(sport) + "/" + id, null, false));
        assertEquals(old.get("levels"), historic.get("levels")); assertEquals(old.get("code"), historic.get("code"));
        assertFalse(historic.get("enabled").asBoolean()); assertEquals(3, historic.get("version").asLong());
        assertEquals(409, a.send("POST", route(sport), body("SYNTH_V1"), true).statusCode());
        assertEquals(List.of("CREATED", "ENABLED", "DISABLED"), db.queryForList(
                "SELECT action FROM matching_sport_level_scale_events WHERE scale_id=? ORDER BY version", String.class, id));
        assertEquals(405, a.send("DELETE", route(sport) + "/" + id, null, true).statusCode());
        assertEquals(405, a.send("PUT", route(sport) + "/" + id, body("REPLACE"), true).statusCode());
    }

    @Test void allMaintenanceRoutesRequireAdminAndCsrfAndRejectForgedIdentity() throws Exception {
        var a = account("ADMIN"); long sport = sport(), id = create(a, sport, "SYNTH_V1").get("id").asLong();
        var guest = new Client(); guest.token();
        assertEquals(401, guest.send("GET", route(sport), null, false).statusCode());
        assertEquals(401, guest.send("POST", route(sport), body("SYNTH_V2"), true).statusCode());
        for (var c : List.of(account(), account("MODERATOR"))) {
            assertEquals(403, c.send("GET", route(sport), null, false).statusCode());
            assertEquals(403, c.send("GET", route(sport) + "/" + id, null, false).statusCode());
            assertEquals(403, c.send("POST", route(sport), body("SYNTH_V2"), true).statusCode());
            assertEquals(403, c.send("PUT", route(sport) + "/" + id + "/state", state(1, true), true).statusCode());
            assertThrows(ApiException.class, () -> service.state(c.user, sport, id, new StateUpdate(1L, true, "越权")));
        }
        assertEquals(403, a.send("POST", route(sport), body("SYNTH_V2"), false).statusCode());
        assertEquals(403, a.send("PUT", route(sport) + "/" + id + "/state", state(1, true), false).statusCode());
        var forged = new HashMap<>(body("SYNTH_V2")); forged.put("actorId", a.user); forged.put("role", "ADMIN");
        assertEquals(400, a.send("POST", route(sport), forged, true).statusCode()); assertEquals(1, events(id));
        // No public dictionary or user-level endpoint has been introduced by this package.
        assertEquals(401, guest.send("GET", "/matching-sports/" + sport + "/level-scales", null, false).statusCode());
    }

    @Test void strictInputsDoNotChangeDefinitionOrVersion() throws Exception {
        var a = account("ADMIN"); long sport = sport(), id = create(a, sport, "SYNTH_V1").get("id").asLong();
        for (Object version : List.of("1", 1.5, 0, -1))
            assertEquals(400, a.send("PUT", route(sport) + "/" + id + "/state", Map.of("expectedVersion", version, "enabled", true, "reason", "合成"), true).statusCode());
        assertEquals(400, a.send("PUT", route(sport) + "/" + id + "/state", Map.of("expectedVersion", 1, "enabled", "true", "reason", "合成"), true).statusCode());
        for (var levels : List.of(List.of(), List.of(Map.of("code", "LEVEL_A", "name", "甲")),
                Collections.nCopies(21, Map.of("code", "LEVEL_A", "name", "甲")),
                Collections.nCopies(2, Map.of("code", "LEVEL_A", "name", "甲")),
                List.of(Map.of("code", "LEVEL_A", "name", "甲", "index", 10), Map.of("code", "LEVEL_B", "name", "乙")))) {
            var invalid = new HashMap<>(body("SYNTH_V2")); invalid.put("levels", levels);
            assertEquals(400, a.send("POST", route(sport), invalid, true).statusCode());
        }
        for (String code : List.of("lower", "X", "中", "A-B", "A".repeat(41))) {
            var invalid = new HashMap<>(body(code));
            assertEquals(400, a.send("POST", route(sport), invalid, true).statusCode());
        }
        for (String q : List.of("page=0", "size=51", "page=1&page=2", "keyword=a&keyword=b", "role=ADMIN"))
            assertEquals(400, a.send("GET", route(sport) + "?" + q, null, false).statusCode());
        for (String badId : List.of("0", "-1", "1.2", "9223372036854775808"))
            assertEquals(400, a.send("GET", "/admin/matching-sports/" + badId + "/level-scales", null, false).statusCode());
        assertEquals(400, a.send("GET", route(sport) + "/" + id + "?role=ADMIN", null, false).statusCode());
        assertEquals(400, a.send("POST", route(sport) + "?page=1", body("SYNTH_V2"), true).statusCode());
        assertEquals(1, count("matching_sport_level_scales", sport)); assertEquals(1, events(id));
    }

    @Test void maximumTwentyLevelsRetainsExactOrderAcrossEnable() throws Exception {
        var a = account("ADMIN"); long sport = sport(); var request = new HashMap<>(body("SYNTH_TWENTY"));
        request.put("levels", java.util.stream.IntStream.range(0, 20)
                .mapToObj(i -> Map.of("code", "LEVEL_" + i, "name", "合成等级" + i)).toList());
        var scale = data(a.send("POST", route(sport), request, true));
        assertEquals(20, scale.get("levelCount").asInt()); assertEquals(20, scale.get("levels").size());
        var enabled = set(a, sport, scale.get("id").asLong(), 1, true);
        assertEquals(scale.get("levels"), enabled.get("levels"));
        for (int i = 0; i < 20; i++) {
            assertEquals(i, enabled.get("levels").get(i).get("index").asInt());
            assertEquals("LEVEL_" + i, enabled.get("levels").get(i).get("code").asText());
        }
    }

    @Test void identifiersCannotCrossSportBoundaries() throws Exception {
        var a = account("ADMIN"); long sport = sport(), other = sport(), id = create(a, sport, "SYNTH_V1").get("id").asLong();
        assertEquals(404, a.send("GET", route(other) + "/" + id, null, false).statusCode());
        assertEquals(404, a.send("PUT", route(other) + "/" + id + "/state", state(1, true), true).statusCode());
        assertEquals(404, a.send("GET", route(Long.MAX_VALUE), null, false).statusCode());
        assertNotEquals(id, create(a, other, "SYNTH_V1").get("id").asLong());
    }

    @Test void paginationUnicodeAndLiteralSearchHaveConsistentTotals() throws Exception {
        var a = account("ADMIN"); long sport = sport();
        for (int i = 0; i < 3; i++) create(a, sport, "SYNTH_" + i);
        var first = data(a.send("GET", route(sport) + "?page=1&size=2", null, false));
        var second = data(a.send("GET", route(sport) + "?page=2&size=2", null, false));
        assertEquals(3, first.get("total").asInt()); assertEquals(2, first.get("items").size());
        assertEquals(1, second.get("items").size());
        assertNotEquals(first.get("items").get(0).get("id"), second.get("items").get(0).get("id"));
        for (String term : List.of("合成水平", "Ω", "_%"))
            assertEquals(3, data(a.send("GET", route(sport) + "?keyword=" + URLEncoder.encode(term, java.nio.charset.StandardCharsets.UTF_8), null, false)).get("total").asInt());
        for (String term : List.of("缺失", "synth_", "' OR 1=1 --"))
            assertEquals(0, data(a.send("GET", route(sport) + "?keyword=" + URLEncoder.encode(term, java.nio.charset.StandardCharsets.UTF_8), null, false)).get("total").asInt());
    }

    @Test void competingVersionsHaveOnlyOneEnabledWinner() throws Exception {
        var a = account("ADMIN"); var b = account("ADMIN"); long sport = sport();
        long one = create(a, sport, "SYNTH_V1").get("id").asLong(), two = create(a, sport, "SYNTH_V2").get("id").asLong();
        assertEquals(List.of(200, 409), race(() -> a.send("PUT", route(sport) + "/" + one + "/state", state(1, true), true).statusCode(),
                () -> b.send("PUT", route(sport) + "/" + two + "/state", state(1, true), true).statusCode()));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM matching_sport_level_scales WHERE sport_id=? AND enabled=TRUE", Long.class, sport));
        assertEquals(3, count("matching_sport_level_scale_events", sport));
    }

    @Test void concurrentEditsAndRepeatedSuccessfulRequestCannotDuplicateAudit() throws Exception {
        var a = account("ADMIN"); var b = account("ADMIN"); long sport = sport(), id = create(a, sport, "SYNTH_V1").get("id").asLong();
        assertEquals(List.of(200, 409), race(() -> a.send("PUT", route(sport) + "/" + id + "/state", state(1, true), true).statusCode(),
                () -> b.send("PUT", route(sport) + "/" + id + "/state", state(1, true), true).statusCode()));
        assertEquals(409, a.send("PUT", route(sport) + "/" + id + "/state", state(1, true), true).statusCode());
        assertEquals(2, events(id));
    }

    @Test void concurrentDuplicateCreationHasOneDefinition() throws Exception {
        var a = account("ADMIN"); var b = account("ADMIN"); long sport = sport();
        assertEquals(List.of(201, 409), race(() -> a.send("POST", route(sport), body("SYNTH_V1"), true).statusCode(),
                () -> b.send("POST", route(sport), body("SYNTH_V1"), true).statusCode()));
        assertEquals(1, count("matching_sport_level_scales", sport)); assertEquals(1, count("matching_sport_level_scale_events", sport));
    }

    List<Integer> race(Callable<Integer> one, Callable<Integer> two) throws Exception {
        var pool = Executors.newFixedThreadPool(2); var go = new CountDownLatch(1);
        try {
            var x = pool.submit(() -> { go.await(); return one.call(); });
            var y = pool.submit(() -> { go.await(); return two.call(); });
            go.countDown(); var codes = new ArrayList<>(List.of(x.get(30, TimeUnit.SECONDS), y.get(30, TimeUnit.SECONDS)));
            Collections.sort(codes); return codes;
        } finally { pool.shutdownNow(); }
    }

    @Test void databaseConstraintsProtectActiveUniquenessLevelsAndHistory() throws Exception {
        var a = account("ADMIN"); long sport = sport(), other = sport();
        long id = create(a, sport, "SYNTH_V1").get("id").asLong(), two = create(a, sport, "SYNTH_V2").get("id").asLong();
        set(a, sport, id, 1, true);
        assertThrows(DataIntegrityViolationException.class, () -> db.update("UPDATE matching_sport_level_scales SET enabled=TRUE WHERE id=?", two));
        mysqlCheck(() -> db.update("UPDATE matching_sport_level_scales SET level_count=1 WHERE id=?", id));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("INSERT INTO matching_sport_scale_levels VALUES(?,2,'LEVEL_A','重复码')", id));
        mysqlCheck(() -> db.update("INSERT INTO matching_sport_scale_levels VALUES(?,20,'LEVEL_C','越界')", id));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("INSERT INTO matching_sport_level_scale_events VALUES(?,?,3,?,'DISABLED','跨项目',UTC_TIMESTAMP(6))", id, other, a.user));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("DELETE FROM matching_sport_level_scales WHERE id=?", id));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("DELETE FROM matching_sports WHERE id=?", sport));
    }

    void mysqlCheck(org.junit.jupiter.api.function.Executable statement) {
        // MySQL CHECK errors use HY000/3819, which Spring does not classify as an integrity exception.
        var error = assertThrows(DataAccessException.class, statement);
        var sql = assertInstanceOf(java.sql.SQLException.class, error.getMostSpecificCause());
        assertEquals(3819, sql.getErrorCode());
    }

    @Test void realAuditForeignKeyFailureRollsBackBothCreateAndState() throws Exception {
        var a = account("ADMIN"); long sport = sport(), id = create(a, sport, "SYNTH_V1").get("id").asLong();
        doAnswer(call -> {
            SportLevelScaleMapper.Row row = call.getArgument(0);
            return db.update("INSERT INTO matching_sport_level_scale_events VALUES(?,?,?,-1,'CREATED','合成外键故障',UTC_TIMESTAMP(6))", row.id, row.sportId, row.version);
        }).when(mapper).event(any(), anyLong(), anyString(), anyString(), any());
        assertThrows(DataIntegrityViolationException.class, () -> service.state(a.user, sport, id, new StateUpdate(1L, true, "回滚")));
        var request = new com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.Create("SYNTH_V2", "合成", List.of(
                new com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.LevelInput("LEVEL_A", "甲"),
                new com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.LevelInput("LEVEL_B", "乙")), "回滚");
        assertThrows(DataIntegrityViolationException.class, () -> service.create(a.user, sport, request));
        assertEquals(1, count("matching_sport_level_scales", sport)); assertEquals(1, events(id));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM matching_sport_scale_levels WHERE scale_id=?", Long.class, id));
        assertFalse(db.queryForObject("SELECT enabled FROM matching_sport_level_scales WHERE id=?", Boolean.class, id));
        assertEquals(1, db.queryForObject("SELECT version FROM matching_sport_level_scales WHERE id=?", Long.class, id));
    }

    @Test void incompleteDefinitionCannotBeEnabled() throws Exception {
        var a = account("ADMIN"); long sport = sport(), id = create(a, sport, "SYNTH_V1").get("id").asLong();
        db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id=? AND level_index=1", id);
        var response = a.send("PUT", route(sport) + "/" + id + "/state", state(1, true), true);
        assertEquals(409, response.statusCode()); assertEquals("SPORT_LEVEL_SCALE_INCOMPLETE", json.readTree(response.body()).get("code").asText());
        assertEquals(1, events(id));
    }

    @Test void parentStopKeepsDefinitionAndDoesNotSelectOrConvertAnotherVersion() throws Exception {
        var a = account("ADMIN"); long sport = sport(), id = create(a, sport, "SYNTH_V1").get("id").asLong();
        set(a, sport, id, 1, true);
        data(a.send("PUT", "/admin/matching-sports/" + sport + "/state", state(1, false), true));
        var scale = data(a.send("GET", route(sport) + "/" + id, null, false));
        assertTrue(scale.get("enabled").asBoolean()); assertEquals(2, scale.get("version").asLong());
        create(a, sport, "SYNTH_V2");
        data(a.send("PUT", "/admin/matching-sports/" + sport + "/state", state(2, true), true));
        assertEquals(scale, data(a.send("GET", route(sport) + "/" + id, null, false)));
    }

    @Test void exhaustedVersionRevokedRoleAndDisabledAccountCannotWrite() throws Exception {
        var a = account("ADMIN"); long sport = sport(), id = create(a, sport, "SYNTH_V1").get("id").asLong();
        db.update("UPDATE matching_sport_level_scales SET version=? WHERE id=?", Long.MAX_VALUE, id);
        assertEquals(409, a.send("PUT", route(sport) + "/" + id + "/state", state(Long.MAX_VALUE, true), true).statusCode());
        db.update("DELETE FROM user_roles WHERE user_id=? AND role='ADMIN'", a.user);
        assertEquals(401, a.send("GET", route(sport), null, false).statusCode());
        assertThrows(ApiException.class, () -> service.state(a.user, sport, id, new StateUpdate(Long.MAX_VALUE, true, "撤权")));
        var b = account("ADMIN"); db.update("UPDATE users SET status='DISABLED' WHERE id=?", b.user);
        assertEquals(401, b.send("GET", route(sport), null, false).statusCode()); assertEquals(1, events(id));
    }

    @Test void openApiDocumentsOnlyAdminMaintenanceAndStringIds() throws Exception {
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/v3/api-docs")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode()); var spec = json.readTree(response.body()); var paths = spec.get("paths");
        assertTrue(paths.get("/api/v1/admin/matching-sports/{sport}/level-scales").has("post"));
        assertTrue(paths.get("/api/v1/admin/matching-sports/{sport}/level-scales/{scale}/state").has("put"));
        assertFalse(paths.has("/api/v1/matching-sports/{sport}/level-scales"));
        var schema = spec.get("components").get("schemas").get("SportLevelScaleDetail").get("properties");
        assertEquals("string", schema.get("id").get("type").asText());
        assertEquals("string", schema.get("sportId").get("type").asText());
        assertFalse(schema.has("reason")); assertFalse(schema.has("actorId")); assertFalse(schema.has("score"));
    }
}
