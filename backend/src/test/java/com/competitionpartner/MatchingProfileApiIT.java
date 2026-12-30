package com.competitionpartner;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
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

/** Black-box aggregate tests: real HTTP, cookies, CSRF and the dedicated MySQL database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.auth-rate-limit.registrations-per-minute=1000", "app.auth-rate-limit.logins-per-minute=1000"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MatchingProfileApiIT {
    private static final String PROFILE = "/me/matching-profile";
    private static final String PASSWORD = "Matching-test-passphrase-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    private final ObjectMapper json = new ObjectMapper();
    private final Set<String> createdEmails = ConcurrentHashMap.newKeySet();

    @BeforeAll void requireRealIsolatedMySql() throws Exception {
        assertEquals("competition_partner_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        try (Connection connection = dataSource.getConnection()) {
            assertEquals("MySQL", connection.getMetaData().getDatabaseProductName());
        }
    }

    @AfterEach void removeOnlyThisTestsAccounts() {
        for (String email : createdEmails) {
            jdbc.update("DELETE r FROM user_roles r JOIN users u ON u.id=r.user_id WHERE u.email_normalized=?", email);
            jdbc.update("DELETE p FROM user_profiles p JOIN users u ON u.id=p.user_id WHERE u.email_normalized=?", email);
            // Only private matching-profile children cascade; never delete the shared skills dictionary.
            jdbc.update("DELETE FROM users WHERE email_normalized=?", email);
        }
        createdEmails.clear();
    }

    private final class Browser {
        private final HttpClient client = HttpClient.newBuilder()
            .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        private String csrf;
        private long userId;
        private JsonNode options;

        HttpResponse<String> send(String method, String path, Object body, boolean withCsrf) throws Exception {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
                .timeout(java.time.Duration.ofSeconds(20));
            if (withCsrf && csrf != null) request.header("X-CSRF-TOKEN", csrf);
            if (body != null) request.header("Content-Type", "application/json");
            request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }

        void refreshCsrf() throws Exception {
            var response = send("GET", "/auth/csrf", null, false);
            assertEquals(200, response.statusCode(), response.body());
            csrf = data(response).get("token").asText();
        }

        JsonNode read() throws Exception {
            var response = send("GET", PROFILE, null, false);
            assertEquals(200, response.statusCode(), response.body());
            return data(response);
        }

        JsonNode options() throws Exception {
            if (options == null) {
                var response = send("GET", "/profile-options", null, false);
                assertEquals(200, response.statusCode(), response.body());
                options = data(response);
            }
            return options;
        }
    }

    private Browser account() throws Exception {
        var browser = new Browser();
        String email = "matching-" + UUID.randomUUID() + "@example.invalid";
        createdEmails.add(email);
        browser.refreshCsrf();
        var registration = browser.send("POST", "/auth/register", Map.of(
            "email", email, "password", PASSWORD, "nickname", "资料接口测试者", "ageBand", "ADULT"), true);
        assertEquals(201, registration.statusCode(), registration.body());
        browser.userId = Long.parseLong(data(registration).get("id").asText());
        var login = browser.send("POST", "/auth/login", Map.of("email", email, "password", PASSWORD), true);
        assertEquals(200, login.statusCode(), login.body());
        browser.refreshCsrf();
        return browser;
    }

    private JsonNode data(HttpResponse<String> response) {
        return json.readTree(response.body()).get("data");
    }

    private Map<String, Object> empty(long version) {
        var body = new LinkedHashMap<String, Object>();
        body.put("expectedVersion", version);
        body.put("timeZone", "Asia/Shanghai");
        body.put("cooperationMode", null);
        body.put("goals", List.of());
        body.put("cooperationPreferences", List.of());
        body.put("skills", List.of());
        body.put("availability", List.of());
        return body;
    }

    private String skillId(Browser browser, int index) throws Exception {
        JsonNode id = browser.options().get("skills").get(index).get("id");
        assertTrue(id.isTextual(), "Dictionary skill IDs must be JSON strings");
        return id.asText();
    }

    private Map<String, Object> populated(Browser browser, long version) throws Exception {
        var body = empty(version);
        body.put("cooperationMode", "HYBRID");
        body.put("goals", List.of("LEARNING", "PORTFOLIO"));
        body.put("cooperationPreferences", List.of("STRUCTURED", "ASYNC"));
        body.put("skills", List.of(skill(skillId(browser, 0), 1), skill(skillId(browser, 1), 5)));
        body.put("availability", List.of(slot(1, 1140, 1260, null, null)));
        return body;
    }

    private Map<String, Object> skill(String id, Object level) {
        var value = new LinkedHashMap<String, Object>();
        value.put("skillId", id);
        value.put("level", level);
        return value;
    }

    private Map<String, Object> slot(Object weekday, Object start, Object end, String from, String to) {
        var value = new LinkedHashMap<String, Object>();
        value.put("weekday", weekday);
        value.put("startMinute", start);
        value.put("endMinute", end);
        value.put("validFrom", from);
        value.put("validTo", to);
        return value;
    }

    private JsonNode save(Browser browser, Map<String, Object> body) throws Exception {
        var response = browser.send("PUT", PROFILE, body, true);
        assertEquals(200, response.statusCode(), response.body());
        return data(response);
    }

    private List<List<Map<String, Object>>> databaseSnapshot(long userId) {
        return List.of(
            jdbc.queryForList("SELECT * FROM user_match_preferences WHERE user_id=?", userId),
            jdbc.queryForList("SELECT * FROM user_skills WHERE user_id=? ORDER BY skill_id", userId),
            jdbc.queryForList("SELECT * FROM user_preference_tags WHERE user_id=? ORDER BY kind,code", userId),
            jdbc.queryForList("SELECT * FROM user_availability WHERE user_id=? ORDER BY id", userId));
    }

    private void rejectWithoutChanging(Browser browser, int status,
                                        Consumer<Map<String, Object>> change) throws Exception {
        JsonNode before = browser.read();
        var databaseBefore = databaseSnapshot(browser.userId);
        var request = populated(browser, before.get("version").asLong());
        change.accept(request);
        var response = browser.send("PUT", PROFILE, request, true);
        assertEquals(status, response.statusCode(), response.body());
        assertEquals(before, browser.read(), "Rejected write must preserve the whole response aggregate");
        assertEquals(databaseBefore, databaseSnapshot(browser.userId), "Rejected write must preserve every private child table and root version");
    }

    @Test void dictionaryContainsControlledOptionsAndAllSixDomains() throws Exception {
        var browser = account();
        JsonNode options = browser.options();
        var domains = new HashSet<String>();
        var ids = new HashSet<String>();
        for (JsonNode item : options.get("skills")) {
            assertTrue(item.get("id").isTextual());
            assertTrue(ids.add(item.get("id").asText()));
            assertFalse(item.get("code").asText().isBlank());
            assertFalse(item.get("name").asText().isBlank());
            domains.add(item.get("domain").asText());
        }
        assertEquals(Set.of("ACADEMIC", "TECHNOLOGY", "ENTREPRENEURSHIP", "ARTS", "SPORTS", "ESPORTS"), domains);
        var levels = new HashSet<Integer>();
        for (JsonNode level : options.get("levels")) levels.add(level.get("value").asInt());
        assertEquals(Set.of(1, 2, 3, 4, 5), levels);
        assertEquals(3, options.get("cooperationModes").size());
        assertEquals(4, options.get("goals").size());
        assertEquals(4, options.get("cooperationPreferences").size());
    }

    @Test void newAccountHasEmptyPrivateAggregateAndOwnVersion() throws Exception {
        var browser = account();
        JsonNode profile = browser.read();
        assertEquals(0, profile.get("version").asLong());
        assertEquals("Asia/Shanghai", profile.get("timeZone").asText());
        assertTrue(profile.get("cooperationMode").isNull());
        for (String field : List.of("skills", "availability", "goals", "cooperationPreferences"))
            assertEquals(0, profile.get(field).size(), field);
        assertNull(profile.get("userId"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM user_match_preferences WHERE user_id=?", Integer.class, browser.userId));
        var me = data(browser.send("GET", "/me", null, false));
        assertEquals("PRIVATE", me.get("visibility").asText());
        assertFalse(me.get("discoverable").asBoolean());
    }

    @Test void replacementPersistsSelfReportedSkillsTagsAndCalendarWithoutChangingBasicProfileVersion() throws Exception {
        var browser = account();
        JsonNode saved = save(browser, populated(browser, 0));
        assertEquals(1, saved.get("version").asLong());
        assertEquals(saved, browser.read());
        assertEquals(2, saved.get("skills").size());
        for (JsonNode selected : saved.get("skills")) {
            assertTrue(selected.get("skillId").isTextual());
            assertEquals("SELF_REPORTED", selected.get("source").asText());
            assertFalse(selected.get("domain").asText().isBlank());
            assertFalse(selected.get("code").asText().isBlank());
            assertFalse(selected.get("name").asText().isBlank());
        }
        assertNull(saved.get("availability").get(0).get("id"));
        assertNull(saved.get("availability").get(0).get("userId"));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM user_skills WHERE user_id=?", Integer.class, browser.userId));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM user_preference_tags WHERE user_id=?", Integer.class, browser.userId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM user_availability WHERE user_id=?", Integer.class, browser.userId));
        assertEquals(0, data(browser.send("GET", "/me", null, false)).get("version").asLong());
    }

    @Test void emptyReplacementClearsAllSectionsAndNullableMode() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        JsonNode cleared = save(browser, empty(1));
        assertEquals(2, cleared.get("version").asLong());
        assertTrue(cleared.get("cooperationMode").isNull());
        for (String field : List.of("skills", "availability", "goals", "cooperationPreferences"))
            assertEquals(0, cleared.get(field).size(), field);
        assertEquals(cleared, browser.read());
        for (String table : List.of("user_skills", "user_preference_tags", "user_availability"))
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id=?", Integer.class, browser.userId));
    }

    @Test void anotherAccountCannotReadOrOverwritePrivateAggregate() throws Exception {
        var alice = account();
        var bob = account();
        JsonNode aliceProfile = save(alice, populated(alice, 0));
        JsonNode bobBefore = bob.read();
        rejectWithoutChanging(bob, 400, body -> body.put("userId", Long.toString(alice.userId)));
        rejectWithoutChanging(bob, 400, body -> body.put("source", "ORGANIZER_CONFIRMED"));
        assertEquals(bobBefore, bob.read());
        assertEquals(aliceProfile, alice.read());
        for (String path : List.of("/users/" + alice.userId + "/matching-profile", "/matching-profiles/" + alice.userId)) {
            assertEquals(404, bob.send("GET", path, null, false).statusCode());
        }
        assertEquals(0, bobBefore.get("skills").size());
    }

    @Test void authenticationAndCsrfAreRequiredAndResponsesCannotBeCached() throws Exception {
        var guest = new Browser();
        assertEquals(401, guest.send("GET", PROFILE, null, false).statusCode());
        assertEquals(401, guest.send("GET", "/profile-options", null, false).statusCode());
        assertEquals(403, guest.send("PUT", PROFILE, empty(0), false).statusCode());
        guest.refreshCsrf();
        assertEquals(401, guest.send("PUT", PROFILE, empty(0), true).statusCode());
        var browser = account();
        var before = databaseSnapshot(browser.userId);
        assertEquals(403, browser.send("PUT", PROFILE, empty(0), false).statusCode());
        assertEquals(before, databaseSnapshot(browser.userId));
        for (String path : List.of(PROFILE, "/profile-options"))
            assertEquals("no-store", browser.send("GET", path, null, false).headers().firstValue("cache-control").orElseThrow());
    }

    @Test void invalidSkillLevelsNeverPartiallyReplaceExistingData() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        String id = skillId(browser, 0);
        for (Object level : Arrays.asList(0, 6, 1.5, null))
            rejectWithoutChanging(browser, 400, body -> body.put("skills", List.of(skill(id, level))));
    }

    @Test void unknownOrMalformedSkillIdsAreRejected() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        for (String id : List.of("999999999999999999", "ACADEMIC:JAVA", "0", "-1", ""))
            rejectWithoutChanging(browser, 400, body -> body.put("skills", List.of(skill(id, 3))));
        String id = skillId(browser, 0);
        rejectWithoutChanging(browser, 400, body -> {
            var value = skill(id, 3);
            value.put("domain", "FORGED_DOMAIN");
            body.put("skills", List.of(value));
        });
    }

    @Test void repeatedSkillsAreRejectedInsteadOfBeingSilentlyDeduplicated() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        String id = skillId(browser, 0);
        rejectWithoutChanging(browser, 400, body -> body.put("skills", List.of(skill(id, 1), skill(id, 5))));
    }

    @Test void invalidIanaZonesAndCooperationModesAreRejected() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        for (String zone : List.of("Mars/Olympus_Mons", "+08:00", "", "Asia/Shanghai "))
            rejectWithoutChanging(browser, 400, body -> body.put("timeZone", zone));
        rejectWithoutChanging(browser, 400, body -> body.put("cooperationMode", "ANYTHING"));
        rejectWithoutChanging(browser, 400, body -> body.put("cooperationMode", "online"));
    }

    @Test void unknownAndDuplicateControlledTagsAreRejected() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        rejectWithoutChanging(browser, 400, body -> body.put("goals", List.of("ADMIN")));
        rejectWithoutChanging(browser, 400, body -> body.put("goals", List.of("LEARNING", "LEARNING")));
        rejectWithoutChanging(browser, 400, body -> body.put("cooperationPreferences", List.of("RANDOM")));
        rejectWithoutChanging(browser, 400, body -> body.put("cooperationPreferences", List.of("ASYNC", "ASYNC")));
    }

    @Test void requiredCollectionsVersionAndCollectionBoundsAreEnforced() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        for (String field : List.of("skills", "availability", "goals", "cooperationPreferences", "expectedVersion", "timeZone")) {
            rejectWithoutChanging(browser, 400, body -> body.put(field, null));
            rejectWithoutChanging(browser, 400, body -> body.remove(field));
        }
        rejectWithoutChanging(browser, 400, body -> body.put("expectedVersion", -1));
        rejectWithoutChanging(browser, 400, body -> body.put("expectedVersion", 1.5));
        rejectWithoutChanging(browser, 400, body -> body.put("skills", Collections.singletonList(null)));
        rejectWithoutChanging(browser, 400, body -> body.put("availability", Collections.singletonList(null)));
        String id = skillId(browser, 0);
        rejectWithoutChanging(browser, 400, body -> body.put("skills", Collections.nCopies(31, skill(id, 3))));
        rejectWithoutChanging(browser, 400, body -> body.put("availability", Collections.nCopies(29, slot(1, 0, 60, null, null))));
    }

    @Test void weekdayAndMinuteBoundsRejectMalformedIntervals() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        var invalid = List.of(slot(0, 0, 60, null, null), slot(8, 0, 60, null, null),
            slot(1, -1, 60, null, null), slot(1, 1440, 1441, null, null),
            slot(1, 0, 0, null, null), slot(1, 0, 1441, null, null),
            slot(1, 60, 60, null, null), slot(1, 1380, 60, null, null),
            slot(1.5, 0, 60, null, null), slot(1, 0.5, 60, null, null));
        for (var value : invalid)
            rejectWithoutChanging(browser, 400, body -> body.put("availability", List.of(value)));
    }

    @Test void adjacentIntervalsAndExplicitlySplitMidnightIntervalsAreAllowed() throws Exception {
        var browser = account();
        var request = empty(0);
        request.put("availability", List.of(slot(1, 0, 60, null, null), slot(1, 60, 1440, null, null),
            slot(2, 0, 60, null, null)));
        JsonNode saved = save(browser, request);
        assertEquals(3, saved.get("availability").size());
        assertEquals(saved, browser.read());
    }

    @Test void identicalWeeklyIntervalsInDisjointDateWindowsAreAllowed() throws Exception {
        var browser = account();
        var request = empty(0);
        request.put("availability", List.of(slot(1, 600, 720, "2027-01-04", "2027-01-10"),
            slot(1, 600, 720, "2027-01-11", "2027-01-17")));
        assertEquals(2, save(browser, request).get("availability").size());
    }

    @Test void intersectingDateWindowsWithoutAnActualSharedWeekdayAreAllowed() throws Exception {
        var browser = account();
        var request = empty(0);
        // Both windows contain a Monday, but their intersection is only Wednesday 2027-01-06.
        request.put("availability", List.of(slot(1, 600, 720, "2027-01-04", "2027-01-06"),
            slot(1, 600, 720, "2027-01-06", "2027-01-11")));
        assertEquals(2, save(browser, request).get("availability").size());
    }

    @Test void realWeeklyOverlapsAndDuplicateIntervalsAreRejected() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        rejectWithoutChanging(browser, 400, body -> body.put("availability", List.of(
            slot(1, 600, 720, null, null), slot(1, 660, 780, null, null))));
        rejectWithoutChanging(browser, 400, body -> body.put("availability", List.of(
            slot(1, 600, 720, null, null), slot(1, 600, 720, null, null))));
        rejectWithoutChanging(browser, 400, body -> body.put("availability", List.of(
            slot(1, 600, 720, "2027-01-04", "2027-01-17"),
            slot(1, 660, 780, "2027-01-11", "2027-01-24"))));
    }

    @Test void emptyMalformedImpossibleAndReversedDatesAreRejected() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        var invalid = List.of(slot(1, 0, 60, "", null), slot(1, 0, 60, null, ""),
            slot(1, 0, 60, "2027/01/04", null), slot(1, 0, 60, "2027-02-30", null),
            slot(1, 0, 60, "2027-01-11", "2027-01-04"),
            slot(1, 0, 60, "0999-12-31", null), slot(1, 0, 60, null, "10000-01-01"),
            slot(1, 0, 60, "2027-01-05", "2027-01-06"));
        for (var value : invalid)
            rejectWithoutChanging(browser, 400, body -> body.put("availability", List.of(value)));
    }

    @Test void disabledAccountLosesDictionaryAndPrivateReadWriteAccess() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        jdbc.update("UPDATE users SET status='DISABLED' WHERE id=?", browser.userId);
        var before = databaseSnapshot(browser.userId);
        assertEquals(401, browser.send("GET", PROFILE, null, false).statusCode());
        assertEquals(401, browser.send("GET", "/profile-options", null, false).statusCode());
        assertEquals(401, browser.send("PUT", PROFILE, empty(1), true).statusCode());
        assertEquals(before, databaseSnapshot(browser.userId));
    }

    @Test void staleRootVersionCannotClearOrReplaceChildren() throws Exception {
        var browser = account();
        save(browser, populated(browser, 0));
        rejectWithoutChanging(browser, 409, body -> {
            body.putAll(empty(0));
            body.put("timeZone", "Europe/Paris");
        });
    }

    @Test void twoSessionsReplacingTheSameRootVersionHaveOneCoherentWinner() throws Exception {
        var alice = account();
        String email = jdbc.queryForObject("SELECT email_normalized FROM users WHERE id=?", String.class, alice.userId);
        var second = new Browser();
        second.refreshCsrf();
        assertEquals(200, second.send("POST", "/auth/login", Map.of("email", email, "password", PASSWORD), true).statusCode());
        second.refreshCsrf();
        var left = populated(alice, 0);
        var right = empty(0);
        right.put("timeZone", "Europe/Paris");
        right.put("cooperationMode", "ONLINE");
        right.put("goals", List.of("AWARD"));
        right.put("skills", List.of(skill(skillId(alice, 2), 4)));
        right.put("availability", List.of(slot(7, 0, 1440, null, null)));
        var barrier = new CyclicBarrier(2);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var a = workers.submit(() -> { barrier.await(); return alice.send("PUT", PROFILE, left, true); });
            var b = workers.submit(() -> { barrier.await(); return second.send("PUT", PROFILE, right, true); });
            var first = a.get(30, TimeUnit.SECONDS);
            var other = b.get(30, TimeUnit.SECONDS);
            assertEquals(Set.of(200, 409), new HashSet<>(List.of(first.statusCode(), other.statusCode())));
            JsonNode winner = data(first.statusCode() == 200 ? first : other);
            assertEquals(1, winner.get("version").asLong());
            assertEquals(winner, alice.read(), "Reader must observe one whole committed aggregate, not mixed child sets");
            assertEquals(winner.get("skills").size(), jdbc.queryForObject("SELECT COUNT(*) FROM user_skills WHERE user_id=?", Integer.class, alice.userId));
            assertEquals(winner.get("availability").size(), jdbc.queryForObject("SELECT COUNT(*) FROM user_availability WHERE user_id=?", Integer.class, alice.userId));
            assertEquals(winner.get("goals").size() + winner.get("cooperationPreferences").size(),
                jdbc.queryForObject("SELECT COUNT(*) FROM user_preference_tags WHERE user_id=?", Integer.class, alice.userId));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test void realMySqlConstraintsRejectInvalidLevelsSkillsAndIntervals() throws Exception {
        var browser = account();
        var before = databaseSnapshot(browser.userId);
        long id = Long.parseLong(skillId(browser, 0));
        assertThrows(DataAccessException.class, () -> jdbc.update(
            "INSERT INTO user_skills(user_id,skill_id,level) VALUES(?,?,0)", browser.userId, id));
        assertThrows(DataAccessException.class, () -> jdbc.update(
            "INSERT INTO user_skills(user_id,skill_id,level) VALUES(?,?,3)", browser.userId, 999999999999999999L));
        assertThrows(DataAccessException.class, () -> jdbc.update(
            "INSERT INTO user_availability(user_id,weekday,start_minute,end_minute) VALUES(?,8,0,60)", browser.userId));
        assertThrows(DataAccessException.class, () -> jdbc.update(
            "INSERT INTO user_availability(user_id,weekday,start_minute,end_minute) VALUES(?,1,120,60)", browser.userId));
        assertThrows(DataAccessException.class, () -> jdbc.update(
            "INSERT INTO user_preference_tags(user_id,kind,code) VALUES(?,'GOAL','FORGED')", browser.userId));
        assertEquals(before, databaseSnapshot(browser.userId));
    }
}
