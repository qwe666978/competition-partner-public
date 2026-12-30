package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.GameRegionDtos.NameUpdate;
import com.competitionpartner.modules.matching.mapper.GameRegionMapper;
import com.competitionpartner.modules.matching.service.GameRegionService;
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
    "app.game-regions.reads-per-minute=1000", "app.game-regions.writes-per-minute=1000",
    "app.game-platforms.reads-per-minute=1000", "app.game-platforms.writes-per-minute=1000",
    "app.game-catalog.reads-per-minute=1000", "app.game-catalog.writes-per-minute=1000"
})
class GameRegionCatalogApiIT {
    static final String PASSWORD = "Synthetic-region-test-password-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired GameRegionService service;
    @MockitoSpyBean GameRegionMapper mapper;
    final ObjectMapper json = new ObjectMapper();
    final List<Long> users = new ArrayList<>(), parents = new ArrayList<>();
    final Map<Long,Long> parentGames = new HashMap<>();

    @BeforeEach void isolated() {
        assertEquals("competition_partner_test", db.queryForObject("SELECT DATABASE()", String.class));
        assertTrue(db.queryForObject("SELECT VERSION()", String.class).startsWith("8."));
    }
    @AfterEach void cleanup() {
        for (long platform : parents) {
            db.update("DELETE FROM matching_game_region_events WHERE platform_id=?", platform);
            db.update("DELETE FROM matching_game_regions WHERE platform_id=?", platform);
            db.update("DELETE FROM matching_game_platform_events WHERE platform_id=?", platform);
            db.update("DELETE FROM matching_game_platforms WHERE id=?", platform);
        }
        for(long game:new HashSet<>(parentGames.values())){
            db.update("DELETE FROM matching_game_events WHERE game_id=?",game);
            db.update("DELETE FROM matching_games WHERE id=?",game);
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
        String email = "platform-region-" + UUID.randomUUID() + "@example.invalid";
        var registered = c.send("POST", "/auth/register", Map.of("email", email, "password", PASSWORD,
                "nickname", "合成区服测试", "ageBand", "ADULT"), true);
        assertEquals(201, registered.statusCode(), registered.body());
        c.user = json.readTree(registered.body()).get("data").get("id").asLong(); users.add(c.user);
        for (String role : roles) db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)", c.user, role);
        data(c.send("POST", "/auth/login", Map.of("email", email, "password", PASSWORD), true));
        c.token(); return c;
    }
    long platform() {
        String code="G_"+UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        db.update("INSERT INTO matching_games(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成游戏',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",code);
        long game=db.queryForObject("SELECT id FROM matching_games WHERE code=?",Long.class,code);
        db.update("INSERT INTO matching_game_platforms(game_id,code,name,enabled,version,created_at,updated_at) VALUES(?,'SYNTH_PLATFORM','合成平台',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",game);
        long id=db.queryForObject("SELECT id FROM matching_game_platforms WHERE game_id=?",Long.class,game);
        parents.add(id);parentGames.put(id,game);return id;
    }
    long gameFor(long platform){return parentGames.getOrDefault(platform,Long.MAX_VALUE);}
    String parentPath(long platform){return "/admin/matching-games/"+gameFor(platform)+"/platforms/"+platform;}
    @Test void unicodeSearchReturnsActualMatchesAndEmptyPage() throws Exception {
        var a=account("ADMIN");long platform=platform();var p=create(a,platform,"UNICODE_ROLE");long id=p.get("id").asLong();
        data(a.send("PUT",admin(platform)+"/"+id+"/name",rename(1,"中文区服甲Ω_%"),true));
        data(a.send("PUT",admin(platform)+"/"+id+"/state",state(2,true),true));
        for(String q:List.of("中文区服甲","Ω","_%")){
            String suffix="?keyword="+URLEncoder.encode(q,java.nio.charset.StandardCharsets.UTF_8);
            for(String path:List.of(available(platform),admin(platform))){
                var page=data(a.send("GET",path+suffix,null,false));
                assertEquals(1,page.get("total").asInt());assertEquals(id,page.get("items").get(0).get("id").asLong());
            }
        }
        for(String q:List.of("缺失Ω漢字","unicode_role")){
            var page=data(a.send("GET",available(platform)+"?keyword="+URLEncoder.encode(q,java.nio.charset.StandardCharsets.UTF_8),null,false));
            assertEquals(0,page.get("total").asInt());assertEquals(0,page.get("items").size());
        }
    }
    String admin(long platform) { return parentPath(platform)+"/regions"; }
    String available(long platform) { return "/matching-games/"+gameFor(platform)+"/platforms/"+platform+"/regions"; }
    Map<String, Object> createBody(String code) { return Map.of("code", code, "name", "合成区服", "reason", "自动化非正式区服资料"); }
    Map<String, Object> state(long version, boolean enabled) { return Map.of("expectedVersion", version, "enabled", enabled, "reason", "合成状态核对"); }
    Map<String, Object> rename(long version, String name) { return Map.of("expectedVersion", version, "name", name, "reason", "合成改名核对"); }
    JsonNode data(HttpResponse<String> response) {
        assertTrue(response.statusCode() == 200 || response.statusCode() == 201, response.body());
        return json.readTree(response.body()).get("data");
    }
    JsonNode create(Client c, long platform, String code) throws Exception {
        var r = c.send("POST", admin(platform), createBody(code), true);
        assertEquals(201, r.statusCode(), r.body()); return data(r);
    }
    Set<String> fields(JsonNode node) { var fields = new HashSet<String>(); node.properties().forEach(e -> fields.add(e.getKey())); return fields; }
    long events(long id) { return db.queryForObject("SELECT COUNT(*) FROM matching_game_region_events WHERE region_id=?", Long.class, id); }

    @Test void lifecycleKeepsPermanentCodesWithinEachPlatform() throws Exception {
        var a = account("ADMIN"); long platform = platform(), other = platform();
        var p = create(a, platform, "SYNTH_REGION"); long id = p.get("id").asLong();
        assertFalse(p.get("enabled").asBoolean()); assertEquals(Long.toString(platform), p.get("platformId").asText());
        assertEquals(0, data(new Client().send("GET", available(platform), null, false)).get("total").asInt());
        data(a.send("PUT", admin(platform) + "/" + id + "/state", state(1, true), true));
        var renamed = data(a.send("PUT", admin(platform) + "/" + id + "/name", rename(2, "合成新区服"), true));
        assertEquals(p.get("code"), renamed.get("code")); assertEquals(p.get("id"), renamed.get("id"));
        var selected = data(new Client().send("GET", available(platform), null, false)).get("items").get(0);
        assertEquals(Set.of("id", "code", "name"), fields(selected));
        data(a.send("PUT", admin(platform) + "/" + id + "/state", state(3, false), true));
        assertEquals(409, a.send("POST", admin(platform), createBody("SYNTH_REGION"), true).statusCode());
        assertNotEquals(id, create(a, other, "SYNTH_REGION").get("id").asLong());
        assertEquals(List.of("CREATED", "ENABLED", "RENAMED", "DISABLED"), db.queryForList(
                "SELECT action FROM matching_game_region_events WHERE region_id=? ORDER BY version", String.class, id));
        assertEquals(List.of("合成区服", "合成区服", "合成新区服", "合成新区服"), db.queryForList(
                "SELECT name_snapshot FROM matching_game_region_events WHERE region_id=? ORDER BY version", String.class, id));
    }

    @Test void parentStopAndRestoreNeverRewriteRegionState() throws Exception {
        var a = account("ADMIN"); long platform = platform(), id = create(a, platform, "SYNTH_REGION").get("id").asLong();
        data(a.send("PUT", admin(platform) + "/" + id + "/state", state(1, true), true));
        data(a.send("PUT", parentPath(platform)+"/state", state(1, false), true));
        var guest = new Client(); var hidden = guest.send("GET", available(platform), null, false);
        assertEquals(404, hidden.statusCode());
        assertEquals(json.readTree(hidden.body()).get("message"), json.readTree(guest.send("GET", available(Long.MAX_VALUE), null, false).body()).get("message"));
        var list = data(a.send("GET", admin(platform), null, true));
        assertTrue(list.get("items").get(0).get("enabled").asBoolean());
        assertEquals(2, list.get("items").get(0).get("version").asLong());
        data(a.send("PUT", admin(platform) + "/" + id + "/name", rename(2, "停用父项下维护的合成区服"), true));
        create(a, platform, "SYNTH_INACTIVE");
        data(a.send("PUT", parentPath(platform)+"/state", state(2, true), true));
        list = data(guest.send("GET", available(platform), null, false));
        assertEquals(1, list.get("total").asInt()); assertEquals(Long.toString(id), list.get("items").get(0).get("id").asText());
        assertEquals(3, events(id));
    }

    @Test void guestUserModeratorCsrfAndForgedIdentityAreRejected() throws Exception {
        var a = account("ADMIN"); long platform = platform(), id = create(a, platform, "SYNTH_REGION").get("id").asLong();
        var guest = new Client(); guest.token();
        assertEquals(401, guest.send("GET", admin(platform), null, false).statusCode());
        var user = account(); var moderator = account("MODERATOR");
        assertEquals(403, user.send("GET", admin(platform), null, false).statusCode());
        assertEquals(403, moderator.send("POST", admin(platform), createBody("SYNTH_DENIED"), true).statusCode());
        assertEquals(403, a.send("PUT", admin(platform) + "/" + id + "/state", state(1, true), false).statusCode());
        assertThrows(ApiException.class, () -> service.rename(user.user, gameFor(platform), platform, id, new NameUpdate(1L, "合成", "越权不能通过")));
        var forged = new HashMap<>(createBody("SYNTH_FORGED")); forged.put("actorId", a.user); forged.put("role", "ADMIN");
        assertEquals(400, a.send("POST", admin(platform), forged, true).statusCode());
        assertEquals(1, events(id));
    }

    @Test void strictBodiesVersionsQueriesAndIdsHaveNoSideEffects() throws Exception {
        var a = account("ADMIN"); long platform = platform(), id = create(a, platform, "SYNTH_REGION").get("id").asLong();
        for (String code : List.of("lower", "X", "含中文", "A-B", "A".repeat(41)))
            assertEquals(400, a.send("POST", admin(platform), createBody(code), true).statusCode());
        for (Object version : List.of("1", 1.1, 0, -1))
            assertEquals(400, a.send("PUT", admin(platform) + "/" + id + "/state", Map.of("expectedVersion", version, "enabled", true, "reason", "合成"), true).statusCode());
        assertEquals(400, a.send("PUT", admin(platform) + "/" + id + "/state", Map.of("expectedVersion", 1, "enabled", "true", "reason", "合成"), true).statusCode());
        for (String name : List.of(" ", "x\u200by", "x\ny", "名".repeat(61)))
            assertEquals(400, a.send("PUT", admin(platform) + "/" + id + "/name", rename(1, name), true).statusCode());
        for (String q : List.of("page=0", "size=51", "page=1&page=2", "keyword=a&keyword=b", "role=ADMIN"))
            assertEquals(400, a.send("GET", available(platform) + "?" + q, null, false).statusCode());
        for (String idValue : List.of("0", "-1", "1.5", "9223372036854775808"))
            assertEquals(400, a.send("GET", "/matching-games/"+gameFor(platform)+"/platforms/"+idValue+"/regions", null, false).statusCode());
        assertEquals(400, a.send("POST", admin(platform) + "?actorId=" + a.user, createBody("SYNTH_EXTRA"), true).statusCode());
        assertEquals(1, events(id));
        assertEquals(1, db.queryForObject("SELECT version FROM matching_game_regions WHERE id=?", Long.class, id));
    }

    @Test void parentAndCodeCannotBeChangedOrDeleted() throws Exception {
        var a = account("ADMIN"); long platform = platform(), other = platform();
        long id = create(a, platform, "SYNTH_REGION").get("id").asLong();
        assertEquals(404, a.send("PUT", admin(other) + "/" + id + "/name", rename(1, "跨游戏伪造"), true).statusCode());
        var body = new HashMap<>(rename(1, "合成")); body.put("platformId", other); body.put("code", "SYNTH_NEW");
        assertEquals(400, a.send("PUT", admin(platform) + "/" + id + "/name", body, true).statusCode());
        assertEquals(404, a.send("DELETE", admin(platform) + "/" + id, null, true).statusCode());
        assertEquals(platform, db.queryForObject("SELECT platform_id FROM matching_game_regions WHERE id=?", Long.class, id));
        assertEquals(0, data(a.send("GET", admin(other), null, true)).get("total").asInt());
    }

    @Test void stablePaginationAndLiteralSearchDoNotExposeOtherPlatforms() throws Exception {
        var a = account("ADMIN"); long platform = platform(), other = platform();
        for (int i = 0; i < 23; i++) create(a, platform, "SYNTH_" + String.format(Locale.ROOT, "%02d", i));
        create(a, other, "SYNTH_00");
        var first = data(a.send("GET", admin(platform) + "?size=20", null, true));
        var last = data(a.send("GET", admin(platform) + "?page=2&size=20", null, true));
        assertEquals(23, first.get("total").asInt()); assertEquals(20, first.get("items").size()); assertEquals(3, last.get("items").size());
        var ids = new HashSet<String>(); for (var row : first.get("items")) ids.add(row.get("id").asText());
        for (var row : last.get("items")) assertTrue(ids.add(row.get("id").asText()));
        assertEquals("SYNTH_00", first.get("items").get(0).get("code").asText());
        assertEquals(1, data(a.send("GET", admin(platform) + "?keyword=SYNTH_00", null, true)).get("total").asInt());
        assertEquals(0, data(a.send("GET", admin(platform) + "?keyword=%27%20OR%201%3D1%20--", null, true)).get("total").asInt());
    }

    @Test void concurrentEditsHaveOneWinnerAndOneAudit() throws Exception {
        var a = account("ADMIN"); var b = account("ADMIN"); long platform = platform(), id = create(a, platform, "SYNTH_REGION").get("id").asLong();
        var pool = Executors.newFixedThreadPool(2); var go = new CountDownLatch(1);
        try {
            var x = pool.submit(() -> { go.await(); return a.send("PUT", admin(platform) + "/" + id + "/state", state(1, true), true).statusCode(); });
            var y = pool.submit(() -> { go.await(); return b.send("PUT", admin(platform) + "/" + id + "/name", rename(1, "合成并发"), true).statusCode(); });
            go.countDown(); var codes = new ArrayList<>(List.of(x.get(30, TimeUnit.SECONDS), y.get(30, TimeUnit.SECONDS))); Collections.sort(codes);
            assertEquals(List.of(200, 409), codes);
        } finally { pool.shutdownNow(); }
        assertEquals(2, events(id));
    }

    @Test void concurrentCreatesRespectTheDatabaseUniqueKey() throws Exception {
        var a = account("ADMIN"); var b = account("ADMIN"); long platform = platform();
        var pool = Executors.newFixedThreadPool(2); var go = new CountDownLatch(1);
        try {
            var x = pool.submit(() -> { go.await(); return a.send("POST", admin(platform), createBody("SYNTH_RACE"), true).statusCode(); });
            var y = pool.submit(() -> { go.await(); return b.send("POST", admin(platform), createBody("SYNTH_RACE"), true).statusCode(); });
            go.countDown(); var codes = new ArrayList<>(List.of(x.get(30, TimeUnit.SECONDS), y.get(30, TimeUnit.SECONDS))); Collections.sort(codes);
            assertEquals(List.of(201, 409), codes);
        } finally { pool.shutdownNow(); }
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM matching_game_regions WHERE platform_id=?", Long.class, platform));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM matching_game_region_events WHERE platform_id=?", Long.class, platform));
    }

    @Test void anActualMysqlAuditConstraintFailureRollsBackTheMutation() throws Exception {
        var a = account("ADMIN"); long platform = platform(), id = create(a, platform, "SYNTH_REGION").get("id").asLong();
        // Replace only the audit insert with a real invalid FK insert; the main UPDATE already ran.
        doAnswer(call -> {
            GameRegionMapper.Row row = call.getArgument(0);
            return db.update("INSERT INTO matching_game_region_events(region_id,platform_id,version,actor_id,action,name_snapshot,reason,created_at) "
                    + "VALUES(?,?,?,-1,'RENAMED',?,'合成外键故障',UTC_TIMESTAMP(6))", row.id, row.platformId, row.version, row.name);
        }).when(mapper).event(any(), anyLong(), anyString(), anyString(), any());
        assertThrows(DataIntegrityViolationException.class,
                () -> service.rename(a.user, gameFor(platform), platform, id, new NameUpdate(1L, "不能保存的新名", "合成回滚")));
        assertEquals("合成区服", db.queryForObject("SELECT name FROM matching_game_regions WHERE id=?", String.class, id));
        assertEquals(1, db.queryForObject("SELECT version FROM matching_game_regions WHERE id=?", Long.class, id));
        assertEquals(1, events(id));
    }

    @Test void mysqlForeignKeysAndUniqueConstraintsProtectHistory() throws Exception {
        var a = account("ADMIN"); long platform = platform(), other = platform(), id = create(a, platform, "SYNTH_REGION").get("id").asLong();
        assertThrows(DataIntegrityViolationException.class, () -> db.update("DELETE FROM matching_game_regions WHERE id=?", id));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("DELETE FROM matching_game_platforms WHERE id=?", platform));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("INSERT INTO matching_game_region_events(region_id,platform_id,version,actor_id,action,name_snapshot,reason,created_at) VALUES(?,?,2,?,'RENAMED','合成','跨游戏错误',UTC_TIMESTAMP(6))", id, other, a.user));
        assertThrows(DataIntegrityViolationException.class, () -> db.update("INSERT INTO matching_game_regions(platform_id,code,name,enabled,version,created_at,updated_at) VALUES(?,'SYNTH_REGION','重复',FALSE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))", platform));
        assertEquals(1, events(id));
    }

    @Test void exhaustedVersionsAndRevokedRolesCannotWrite() throws Exception {
        var a = account("ADMIN"); long platform = platform(), id = create(a, platform, "SYNTH_REGION").get("id").asLong();
        db.update("UPDATE matching_game_regions SET version=? WHERE id=?", Long.MAX_VALUE, id);
        assertEquals(409, a.send("PUT", admin(platform) + "/" + id + "/state", state(Long.MAX_VALUE, true), true).statusCode());
        db.update("DELETE FROM user_roles WHERE user_id=? AND role='ADMIN'", a.user);
        assertEquals(401, a.send("GET", admin(platform), null, false).statusCode());
        assertEquals(200, a.send("GET", available(platform), null, false).statusCode());
        assertThrows(ApiException.class, () -> service.rename(a.user, gameFor(platform), platform, id, new NameUpdate(Long.MAX_VALUE, "不能改", "角色已撤销")));
        assertEquals(1, events(id));
    }

    @Test void regionCanBePreparedWhileItsPlatformIsDisabled()throws Exception{
        var a=account("ADMIN");long platform=platform();
        data(a.send("PUT",parentPath(platform)+"/state",state(1,false),true));
        long id=create(a,platform,"SYNTH_STAGED").get("id").asLong();
        data(a.send("PUT",admin(platform)+"/"+id+"/state",state(1,true),true));
        assertEquals(404,new Client().send("GET",available(platform),null,false).statusCode());
        var staged=data(a.send("GET",admin(platform),null,false)).get("items").get(0);assertTrue(staged.get("enabled").asBoolean());assertEquals(2,staged.get("version").asLong());
        data(a.send("PUT",parentPath(platform)+"/state",state(2,true),true));
        var visible=data(new Client().send("GET",available(platform),null,false));assertEquals(Long.toString(id),visible.get("items").get(0).get("id").asText());assertEquals(2,events(id));
    }
    @Test void concurrentParentDisableAndRegionEnablePreserveBothStates()throws Exception{
        var a=account("ADMIN");var b=account("ADMIN");long platform=platform(),id=create(a,platform,"SYNTH_RACE").get("id").asLong();
        var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
        try{
            var parent=pool.submit(()->{go.await();return b.send("PUT",parentPath(platform)+"/state",state(1,false),true);});
            var child=pool.submit(()->{go.await();return a.send("PUT",admin(platform)+"/"+id+"/state",state(1,true),true);});go.countDown();
            assertEquals(200,parent.get(30,TimeUnit.SECONDS).statusCode());assertEquals(200,child.get(30,TimeUnit.SECONDS).statusCode());
        }finally{pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
        assertEquals(404,new Client().send("GET",available(platform),null,false).statusCode());
        assertTrue(data(a.send("GET",admin(platform),null,false)).get("items").get(0).get("enabled").asBoolean());
        data(a.send("PUT",parentPath(platform)+"/state",state(2,true),true));
        assertEquals(Long.toString(id),data(new Client().send("GET",available(platform),null,false)).get("items").get(0).get("id").asText());assertEquals(2,events(id));
    }
    @Test void openApiUsesDistinctMinimalSchemasAndStringIdentifiers() throws Exception {
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/v3/api-docs")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        var spec = json.readTree(response.body());
        assertTrue(spec.get("paths").get("/api/v1/matching-games/{game}/platforms/{platform}/regions").has("get"));
        assertTrue(spec.get("paths").get("/api/v1/admin/matching-games/{game}/platforms/{platform}/regions/{region}/name").has("put"));
        var schemas = spec.get("components").get("schemas");
        var publicFields = schemas.get("GameRegionPublicRegion").get("properties");
        assertEquals(Set.of("id", "code", "name"), fields(publicFields));
        assertEquals("string", publicFields.get("id").get("type").asText());
        assertEquals("string", schemas.get("GameRegionAdminRegion").get("properties").get("platformId").get("type").asText());
        assertEquals("string", schemas.get("GameRegionAdminRegion").get("properties").get("gameId").get("type").asText());
    }
    @Test void bothAncestorsMustBeEnabledAndRestoringOneNeverEnablesOtherRows()throws Exception{
        var a=account("ADMIN");long platform=platform(),game=gameFor(platform);
        long on=create(a,platform,"ON_REGION").get("id").asLong();create(a,platform,"OFF_REGION");
        data(a.send("PUT",admin(platform)+"/"+on+"/state",state(1,true),true));
        data(a.send("PUT","/admin/matching-games/"+game+"/state",state(1,false),true));
        assertEquals(404,new Client().send("GET",available(platform),null,false).statusCode());
        create(a,platform,"WHILE_GAME_OFF");
        data(a.send("PUT",parentPath(platform)+"/state",state(1,false),true));
        data(a.send("PUT","/admin/matching-games/"+game+"/state",state(2,true),true));
        assertEquals(404,new Client().send("GET",available(platform),null,false).statusCode());
        data(a.send("PUT",parentPath(platform)+"/state",state(2,true),true));
        var rows=data(new Client().send("GET",available(platform),null,false));
        assertEquals(1,rows.get("total").asInt());assertEquals(Long.toString(on),rows.get("items").get(0).get("id").asText());
        assertEquals(2,events(on));assertEquals(3,data(a.send("GET",admin(platform),null,false)).get("total").asInt());
    }
    @Test void siblingPlatformsInOneGameKeepSeparateRegionNamespaces()throws Exception{
        var a=account("ADMIN");long platform=platform(),game=gameFor(platform);
        db.update("INSERT INTO matching_game_platforms(game_id,code,name,enabled,version,created_at,updated_at) VALUES(?,'SIBLING','合成兄弟平台',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",game);
        long sibling=db.queryForObject("SELECT id FROM matching_game_platforms WHERE game_id=? AND code='SIBLING'",Long.class,game);
        parents.add(sibling);parentGames.put(sibling,game);
        var one=create(a,platform,"SAME_REGION");var two=create(a,sibling,"SAME_REGION");
        assertNotEquals(one.get("id"),two.get("id"));assertEquals(Long.toString(game),one.get("gameId").asText());
        assertEquals(one.get("gameId"),two.get("gameId"));assertNotEquals(one.get("platformId"),two.get("platformId"));
        assertEquals(404,a.send("PUT",admin(sibling)+"/"+one.get("id").asText()+"/name",rename(1,"不可换绑"),true).statusCode());
    }
    @Test void aPlatformFromAnotherGameCannotBeUsedInAnyNestedRoute()throws Exception{
        var a=account("ADMIN");long platform=platform(),other=platform(),id=create(a,platform,"SCOPED").get("id").asLong();
        String forged="/admin/matching-games/"+gameFor(other)+"/platforms/"+platform+"/regions";
        assertEquals(404,a.send("GET",forged,null,false).statusCode());
        assertEquals(404,a.send("POST",forged,createBody("FORGED"),true).statusCode());
        assertEquals(404,a.send("PUT",forged+"/"+id+"/name",rename(1,"不可伪造"),true).statusCode());
        assertEquals(404,new Client().send("GET",forged.replace("/admin/","/"),null,false).statusCode());
        assertEquals(1,events(id));
    }
    @Test void gameDisableAndRegionEnableCanBothCommitWithoutRewritingChildState()throws Exception{
        var a=account("ADMIN");var b=account("ADMIN");long platform=platform(),game=gameFor(platform),id=create(a,platform,"GAME_RACE").get("id").asLong();
        var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
        try{
            var x=pool.submit(()->{go.await();return a.send("PUT","/admin/matching-games/"+game+"/state",state(1,false),true).statusCode();});
            var y=pool.submit(()->{go.await();return b.send("PUT",admin(platform)+"/"+id+"/state",state(1,true),true).statusCode();});go.countDown();
            assertEquals(200,x.get(30,TimeUnit.SECONDS));assertEquals(200,y.get(30,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
        assertEquals(404,new Client().send("GET",available(platform),null,false).statusCode());
        data(a.send("PUT","/admin/matching-games/"+game+"/state",state(2,true),true));
        assertEquals(1,data(new Client().send("GET",available(platform),null,false)).get("total").asInt());assertEquals(2,events(id));
    }
    @Test void invalidIdentifiersAtEveryLevelAreRejectedWithoutMutation()throws Exception{
        var a=account("ADMIN");long platform=platform(),game=gameFor(platform),id=create(a,platform,"IDS").get("id").asLong();
        for(String bad:List.of("0","01","-1","1.5","9223372036854775808")){
            assertEquals(400,a.send("GET","/matching-games/"+bad+"/platforms/"+platform+"/regions",null,false).statusCode());
            assertEquals(400,a.send("GET","/matching-games/"+game+"/platforms/"+bad+"/regions",null,false).statusCode());
            assertEquals(400,a.send("PUT",admin(platform)+"/"+bad+"/state",state(1,true),true).statusCode());
        }
        assertEquals(1,events(id));
    }
}
