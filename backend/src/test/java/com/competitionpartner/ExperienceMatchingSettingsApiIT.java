package com.competitionpartner;

import com.competitionpartner.modules.resume.dto.ExperienceMatchingSettingsDtos.Category;
import com.competitionpartner.modules.resume.mapper.ExperienceMatchingSettingsMapper;
import com.competitionpartner.modules.resume.mapper.ExperienceMatchingSettingsMapper.Stored;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual HTTP, session/CSRF and MySQL. Self-reported counts are never official proof. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "app.auth-rate-limit.registrations-per-minute=1000",
    "app.auth-rate-limit.logins-per-minute=1000",
    "app.experiences.reads-per-minute=1000",
    "app.experiences.writes-per-minute=1000",
    "app.experience-matching-settings.reads-per-minute=1000",
    "app.experience-matching-settings.writes-per-minute=1000"
})
class ExperienceMatchingSettingsApiIT extends ExperienceLinkTestSupport {
    @MockitoSpyBean ExperienceMatchingSettingsMapper settingsMapper;
    static final String PATH = "/me/experience-matching-settings";
    static final String POLICY = "EXPERIENCE_MATCHING_SETTINGS_V1";
    static final long MAX_VERSION = 9007199254740991L;
    static final List<String> DOMAINS = List.of(
        "ACADEMIC", "TECHNOLOGY", "ENTREPRENEURSHIP", "ARTS", "SPORTS", "ESPORTS", "OTHER");

    @AfterEach void clearMatchingSettings() {
        reset(settingsMapper);
        for (long user : users) {
            for (String table : List.of("experience_matching_requests", "experience_matching_events",
                    "experience_matching_zero_domains", "experience_matching_settings")) {
                db.update("DELETE FROM " + table + " WHERE user_id=?", user);
            }
        }
    }

    JsonNode settings(Client client) throws Exception {
        return data(client.send("GET", PATH, null, null, false), 200);
    }
    Map<String,Object> settingsBody(long version, boolean use, boolean display, String... zeroDomains) {
        return new LinkedHashMap<>(Map.of("policyVersion", POLICY, "expectedVersion", version,
            "useForMatching", use, "displaySummary", display,
            "zeroExperienceDomains", List.of(zeroDomains), "confirmed", true));
    }
    HttpResponse<String> save(Client client, long version, boolean use, boolean display,
            String... zeroDomains) throws Exception {
        return client.send("PUT", PATH, settingsBody(version, use, display, zeroDomains), key(), true);
    }
    JsonNode domain(JsonNode settings, String code) {
        for (JsonNode item : settings.path("domains")) {
            if (code.equals(item.path("categoryCode").asText())) return item;
        }
        fail("Missing domain " + code);
        return null;
    }
    void state(JsonNode settings, String code, String state, Long count) {
        var entry = domain(settings, code);
        assertEquals(state, entry.get("state").asText());
        if (count == null) assertTrue(entry.get("count").isNull());
        else assertEquals(count.longValue(), entry.get("count").asLong());
        assertEquals(Set.of("categoryCode", "state", "count"), names(entry));
    }
    Set<String> names(JsonNode node) {
        return node.properties().stream().map(Map.Entry::getKey).collect(Collectors.toSet());
    }
    int rows(String table, Client client) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id=?", Integer.class, client.user);
    }
    JsonNode create(Client client, String category, String requestKey) throws Exception {
        var body = content(); body.put("categoryCode", category);
        return data(client.create(body, requestKey), 201);
    }
    HttpResponse<String> move(Client client, String id, long version, String category, String requestKey) throws Exception {
        var body = updateBody(version, "合成经历领域修订（非真实）");
        ((Map<String,Object>) body.get("content")).put("categoryCode", category);
        return client.send("PATCH", path(id), body, requestKey, true);
    }
    void error(HttpResponse<String> response, int status, String code) {
        assertEquals(status, response.statusCode(), response.body());
        assertEquals(code, json.readTree(response.body()).get("code").asText());
    }

    @Test void defaultsDenyBothGrantsAndNeverInferAnEmptyListAsZero() throws Exception {
        var client = account();
        var view = settings(client);
        assertEquals(POLICY, view.get("policyVersion").asText());
        assertEquals(0, view.get("version").asLong());
        assertFalse(view.get("useForMatching").asBoolean());
        assertFalse(view.get("displaySummary").asBoolean());
        assertEquals(Set.of("policyVersion", "version", "useForMatching", "displaySummary", "domains"), names(view));
        assertEquals(DOMAINS, view.get("domains").values().stream()
            .map(d -> d.get("categoryCode").asText()).toList());
        for (String code : DOMAINS) state(view, code, "UNDECLARED", null);
        assertEquals(view, settings(client));
        assertEquals(0, rows("experience_matching_settings", client));
        assertEquals(0, rows("experience_matching_events", client));
    }

    @Test void currentPrivateSelfReportsAreCountedOnceInEachOfSevenDomains() throws Exception {
        var client = account();
        for (String code : DOMAINS) create(client, code, key());
        var view = settings(client);
        for (String code : DOMAINS) state(view, code, "SELF_REPORTED", 1L);
        assertFalse(view.get("useForMatching").asBoolean());
        assertFalse(view.get("displaySummary").asBoolean());
        assertFalse(view.toString().contains("合成"));
        assertFalse(view.toString().contains("award"));
        assertFalse(view.toString().contains("evidence"));
        assertEquals(7, client.list().get("total").asInt());
    }

    @Test void revisionAwardAndTeamAssociationDoNotInflateCountOrInvalidateOtherDomain() throws Exception {
        var client = account(); data(save(client, 0, false, false, "ARTS"), 200);
        String id = create(client, "TECHNOLOGY", key()).get("id").asText();
        data(patch(client, id, 1, "合成同领域第二版", key()), 200);
        var award = new LinkedHashMap<String,Object>();
        award.put("expectedVersion", 2); award.put("name", "合成自述奖项");
        award.put("levelText", ""); award.put("awardedOn", null);
        data(client.send("POST", path(id) + "/awards", award, key(), true), 200);
        var source = source(client, "TECHNOLOGY", true);
        associate(client, id, 3, source);
        data(client.send("POST", path(id) + "/team-link", command(4, "UNLINK", null), key(), true), 200);
        var view = settings(client);
        state(view, "TECHNOLOGY", "SELF_REPORTED", 1L);
        state(view, "ARTS", "DECLARED_ZERO", 0L);
        assertEquals(1, view.get("version").asLong());
        assertEquals(5, history(client, id).get("total").asInt());
        assertEquals(1, rows("experience_matching_events", client));
    }

    @Test void explicitZeroSelectionIsCanonicalAndOmittingItClearsOnlyThatDeclaration() throws Exception {
        var client = account();
        var receipt = data(save(client, 0, false, false, "ESPORTS", "ARTS", "ACADEMIC"), 200);
        assertEquals(List.of("ACADEMIC", "ARTS", "ESPORTS"), receipt.get("zeroExperienceDomains")
            .values().stream().map(JsonNode::asText).toList());
        assertEquals(Set.of("policyVersion", "version", "useForMatching", "displaySummary", "zeroExperienceDomains"), names(receipt));
        var view = settings(client);
        for (String code : List.of("ACADEMIC", "ARTS", "ESPORTS")) state(view, code, "DECLARED_ZERO", 0L);
        state(view, "TECHNOLOGY", "UNDECLARED", null);
        data(save(client, 1, false, false, "ARTS"), 200);
        state(settings(client), "ACADEMIC", "UNDECLARED", null);
        state(settings(client), "ARTS", "DECLARED_ZERO", 0L);
    }

    @Test void grantDisplayAndRevocationDoNotChangeAnyOtherConsentOrPrivateRecord() throws Exception {
        var client = account(); create(client, "ARTS", key());
        var profile = data(client.send("GET", "/me", null, null, false), 200);
        var oldConsent = data(client.send("GET", "/me/matching-consent", null, null, false), 200);
        var cooperation = data(client.send("GET", "/me/cooperation-preference", null, null, false), 200);
        var location = data(client.send("GET", "/me/location-preference", null, null, false), 200);
        var experiences = client.list();
        data(save(client, 0, true, false, "SPORTS"), 200);
        data(save(client, 1, true, true, "SPORTS"), 200);
        data(save(client, 2, false, false, "SPORTS"), 200);
        assertEquals(profile, data(client.send("GET", "/me", null, null, false), 200));
        assertEquals(oldConsent, data(client.send("GET", "/me/matching-consent", null, null, false), 200));
        assertEquals(cooperation, data(client.send("GET", "/me/cooperation-preference", null, null, false), 200));
        assertEquals(location, data(client.send("GET", "/me/location-preference", null, null, false), 200));
        assertEquals(experiences, client.list());
        state(settings(client), "ARTS", "SELF_REPORTED", 1L);
        state(settings(client), "SPORTS", "DECLARED_ZERO", 0L);
        assertFalse(db.queryForObject("SELECT discoverable FROM user_profiles WHERE user_id=?", Boolean.class, client.user));
        assertFalse(db.queryForObject("SELECT team_invitations_enabled FROM user_profiles WHERE user_id=?", Boolean.class, client.user));
    }

    @Test void inconsistentDisplayOrRevocationRejectsTheWholeSave() throws Exception {
        var client = account();
        error(save(client, 0, false, true, "ARTS"), 400, "EXPERIENCE_DISPLAY_REQUIRES_USE");
        assertEquals(0, rows("experience_matching_settings", client));
        data(save(client, 0, true, true, "ARTS"), 200);
        var before = settings(client);
        error(save(client, 1, false, true), 400, "EXPERIENCE_DISPLAY_REQUIRES_USE");
        assertEquals(before, settings(client));
        assertEquals(1, rows("experience_matching_events", client));
    }

    @Test void positiveCurrentCountRejectsZeroAtomicallyEvenWhenUseIsOff() throws Exception {
        var client = account(); create(client, "TECHNOLOGY", key());
        error(save(client, 0, false, false, "ARTS", "TECHNOLOGY"), 409, "EXPERIENCE_ZERO_CONFLICT");
        state(settings(client), "ARTS", "UNDECLARED", null);
        state(settings(client), "TECHNOLOGY", "SELF_REPORTED", 1L);
        assertEquals(0, rows("experience_matching_settings", client));
        assertEquals(0, rows("experience_matching_zero_domains", client));
        assertEquals(0, rows("experience_matching_requests", client));
    }

    @Test void creatingAnExperienceInvalidatesOnlyMatchingZeroAndDoesNotRestoreItOnReplay() throws Exception {
        var client = account(); String requestKey = key();
        var originalBody = settingsBody(0, true, true, "TECHNOLOGY", "ARTS");
        var original = data(client.send("PUT", PATH, originalBody, requestKey, true), 200);
        String createKey = key(); var item = create(client, "TECHNOLOGY", createKey);
        var current = settings(client);
        assertEquals(2, current.get("version").asLong());
        assertTrue(current.get("useForMatching").asBoolean());
        assertTrue(current.get("displaySummary").asBoolean());
        state(current, "TECHNOLOGY", "SELF_REPORTED", 1L);
        state(current, "ARTS", "DECLARED_ZERO", 0L);
        assertEquals(original, data(client.send("PUT", PATH, originalBody, requestKey, true), 200));
        assertEquals(current, settings(client));
        assertEquals(item, create(client, "TECHNOLOGY", createKey));
        assertEquals(current, settings(client));
        assertEquals(2, rows("experience_matching_events", client));
        assertEquals(1, rows("experience_matching_requests", client));
    }

    @Test void changingDomainInvalidatesTargetZeroAndMovingOutDoesNotDeclareZero() throws Exception {
        var client = account(); String id = create(client, "TECHNOLOGY", key()).get("id").asText();
        data(save(client, 0, false, false, "ARTS"), 200);
        data(move(client, id, 1, "ARTS", key()), 200);
        var changed = settings(client);
        assertEquals(2, changed.get("version").asLong());
        state(changed, "TECHNOLOGY", "UNDECLARED", null);
        state(changed, "ARTS", "SELF_REPORTED", 1L);
        data(move(client, id, 2, "TECHNOLOGY", key()), 200);
        state(settings(client), "ARTS", "UNDECLARED", null);
        state(settings(client), "TECHNOLOGY", "SELF_REPORTED", 1L);
        assertEquals(2, settings(client).get("version").asLong());
    }

    @Test void oldEditReceiptNeverReinvalidatesADeclarationOrRecountsAnOldDomain() throws Exception {
        var client = account(); String id = create(client, "TECHNOLOGY", key()).get("id").asText();
        String moveKey = key(); var second = data(move(client, id, 1, "ARTS", moveKey), 200);
        data(move(client, id, 2, "TECHNOLOGY", key()), 200);
        data(save(client, 0, false, false, "ARTS"), 200);
        var before = settings(client);
        assertEquals(second, data(move(client, id, 1, "ARTS", moveKey), 200));
        assertEquals(before, settings(client));
        state(before, "ARTS", "DECLARED_ZERO", 0L);
        state(before, "TECHNOLOGY", "SELF_REPORTED", 1L);
    }

    @Test void staleVersionAndReusedKeyCannotOverwriteCurrentConsent() throws Exception {
        var client = account(); String firstKey = key();
        var originalBody = settingsBody(0, true, false, "ARTS", "TECHNOLOGY");
        var first = data(client.send("PUT", PATH, originalBody, firstKey, true), 200);
        data(save(client, 1, false, false), 200);
        var current = settings(client);
        var equivalent = settingsBody(0, true, false, "TECHNOLOGY", "ARTS");
        assertEquals(first, data(client.send("PUT", PATH, equivalent, firstKey, true), 200));
        assertEquals(current, settings(client));
        error(client.send("PUT", PATH, settingsBody(0, false, false), firstKey, true), 409, "IDEMPOTENCY_CONFLICT");
        error(save(client, 1, true, true), 409, "EXPERIENCE_MATCHING_CHANGED");
        assertEquals(current, settings(client));
        assertEquals(2, rows("experience_matching_events", client));
    }

    @Test void twoUsersCanReuseTheSameRequestKeyWithoutSharingSettings() throws Exception {
        var a = account(); var b = account(); String common = key();
        data(a.send("PUT", PATH, settingsBody(0, true, true, "ARTS"), common, true), 200);
        data(b.send("PUT", PATH, settingsBody(0, false, false, "SPORTS"), common, true), 200);
        state(settings(a), "SPORTS", "UNDECLARED", null);
        state(settings(b), "ARTS", "UNDECLARED", null);
        assertFalse(settings(b).get("useForMatching").asBoolean());
    }

    @Test void guestsCsrfSpoofedActorsAndAdminCannotReadOrWriteSomebodyElse() throws Exception {
        var owner = account(); data(save(owner, 0, true, true, "ARTS"), 200);
        var guest = new Client(); guest.token();
        assertEquals(401, guest.send("GET", PATH, null, null, false).statusCode());
        assertEquals(401, guest.send("PUT", PATH, settingsBody(0, false, false), key(), true).statusCode());
        assertEquals(403, owner.send("PUT", PATH, settingsBody(1, false, false), key(), false).statusCode());
        var other = account(); db.update("INSERT INTO user_roles VALUES(?,'ADMIN')", other.user);
        data(other.send("POST", "/auth/login", Map.of("email", other.email, "password", password), null, true), 200); other.token();
        for (String field : List.of("userId", "actorId", "ownerId", "role")) {
            var body = settingsBody(0, false, false); body.put(field, field.equals("role") ? "ADMIN" : owner.user);
            assertEquals(400, other.send("PUT", PATH, body, key(), true).statusCode());
        }
        assertEquals(400, other.send("GET", PATH + "?userId=" + owner.user, null, null, false).statusCode());
        assertEquals(400, other.send("PUT", PATH + "?role=ADMIN", settingsBody(0, false, false), key(), true).statusCode());
        assertEquals(404, other.send("GET", "/users/" + owner.user + "/experience-matching-settings", null, null, false).statusCode());
        assertEquals(0, settings(other).get("version").asLong());
        assertTrue(settings(owner).get("useForMatching").asBoolean());
    }

    @Test void strictPrimitiveTypesRequiredFieldsPolicyAndKeysAreValidated() throws Exception {
        var client = account();
        for (String field : settingsBody(0, false, false).keySet()) {
            var body = settingsBody(0, false, false); body.remove(field);
            assertEquals(400, client.send("PUT", PATH, body, key(), true).statusCode(), field);
            body = settingsBody(0, false, false); body.put(field, null);
            assertEquals(400, client.send("PUT", PATH, body, key(), true).statusCode(), field);
        }
        for (Object version : List.of(-1, "0", 0.0, true, new java.math.BigInteger("9007199254740992"))) {
            var body = settingsBody(0, false, false); body.put("expectedVersion", version);
            assertEquals(400, client.send("PUT", PATH, body, key(), true).statusCode());
        }
        for (String field : List.of("confirmed", "useForMatching", "displaySummary")) {
            for (Object value : List.of("true", 1)) {
                var body = settingsBody(0, false, false); body.put(field, value);
                assertEquals(400, client.send("PUT", PATH, body, key(), true).statusCode());
            }
        }
        var unconfirmed = settingsBody(0, false, false); unconfirmed.put("confirmed", false);
        assertEquals(400, client.send("PUT", PATH, unconfirmed, key(), true).statusCode());
        var policy = settingsBody(0, false, false); policy.put("policyVersion", "FUTURE_POLICY");
        assertEquals(400, client.send("PUT", PATH, policy, key(), true).statusCode());
        for (String requestKey : Arrays.asList(null, "short", "invalid.key.906240517", "x".repeat(101))) {
            assertEquals(400, client.send("PUT", PATH, settingsBody(0, false, false), requestKey, true).statusCode());
        }
        assertEquals(0, rows("experience_matching_events", client));
    }

    @Test void domainListsRejectDuplicatesUnknownValuesNestedNumbersAndOversize() throws Exception {
        var client = account();
        for (Object value : List.of(List.of("ARTS", "ARTS"), List.of("arts"), List.of("UNKNOWN"),
                List.of(1), List.of(List.of("ARTS")), Collections.nCopies(8, "ACADEMIC"), "ARTS")) {
            var body = settingsBody(0, false, false); body.put("zeroExperienceDomains", value);
            assertEquals(400, client.send("PUT", PATH, body, key(), true).statusCode());
        }
        var body = settingsBody(0, false, false); body.put("zeroExperienceDomains", Arrays.asList("ARTS", null));
        assertEquals(400, client.send("PUT", PATH, body, key(), true).statusCode());
        for (String query : List.of("?x=1", "?page=1&page=2", "?userId=1")) {
            assertEquals(400, client.send("GET", PATH + query, null, null, false).statusCode());
            assertEquals(400, client.send("PUT", PATH + query, settingsBody(0, false, false), key(), true).statusCode());
        }
        assertEquals(0, rows("experience_matching_settings", client));
    }

    @Test void teenCanMaintainPrivateDeclarationsButOnlyCloseBothGrants() throws Exception {
        var client = account(); data(save(client, 0, true, true, "ARTS"), 200);
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?", client.user);
        assertEquals(403, save(client, 1, true, false, "ARTS").statusCode());
        assertEquals(403, save(client, 1, true, true, "ARTS").statusCode());
        data(save(client, 1, false, false, "SPORTS"), 200);
        state(settings(client), "SPORTS", "DECLARED_ZERO", 0L);
        assertFalse(settings(client).get("useForMatching").asBoolean());
        assertFalse(settings(client).get("displaySummary").asBoolean());
    }

    @Test void disabledOrLoggedOutAccountCannotReadOrReplayOldSuccess() throws Exception {
        var client = account(); String requestKey = key(); var body = settingsBody(0, true, true);
        data(client.send("PUT", PATH, body, requestKey, true), 200);
        db.update("UPDATE users SET status='DISABLED' WHERE id=?", client.user);
        assertEquals(401, client.send("GET", PATH, null, null, false).statusCode());
        assertEquals(401, client.send("PUT", PATH, body, requestKey, true).statusCode());
        var loggedOut = account();
        assertEquals(204, loggedOut.send("POST", "/auth/logout", null, null, true).statusCode());
        assertEquals(401, loggedOut.send("GET", PATH, null, null, false).statusCode());
    }

    @Test void readsAndReceiptsAreNoStoreAndNeverExposeContentOrEvidence() throws Exception {
        var client = account(); create(client, "ARTS", key());
        var read = client.send("GET", PATH, null, null, false);
        var write = save(client, 0, true, true, "ACADEMIC");
        for (var response : List.of(read, write)) {
            assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
            for (String forbidden : List.of("ownerId", "email", "title", "roleText", "resultText", "awardId", "evidence", "requestHash", "reviewer")) {
                assertFalse(response.body().contains("\"" + forbidden + "\""), forbidden);
            }
        }
        assertFalse(data(write, 200).has("domains"));
        assertFalse(data(write, 200).has("count"));
    }

    @Test void concurrentFirstSavesHaveOneWinnerWithoutDuplicateAudit() throws Exception {
        var client = account(); var go = new CountDownLatch(1); var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> { go.await(); return save(client, 0, true, false, "ARTS").statusCode(); });
            var b = pool.submit(() -> { go.await(); return save(client, 0, false, false, "TECHNOLOGY").statusCode(); });
            go.countDown(); var codes = new ArrayList<>(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)));
            Collections.sort(codes); assertEquals(List.of(200, 409), codes);
            assertEquals(1, settings(client).get("version").asLong());
            assertEquals(1, rows("experience_matching_events", client));
            assertEquals(1, rows("experience_matching_requests", client));
        } finally { pool.shutdownNow(); }
    }

    @Test void concurrentSameKeyReturnsExactlyOneReceiptAndAudit() throws Exception {
        var client = account(); String requestKey = key(); var body = settingsBody(0, true, true, "ARTS");
        var go = new CountDownLatch(1); var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> { go.await(); return data(client.send("PUT", PATH, body, requestKey, true), 200); });
            var b = pool.submit(() -> { go.await(); return data(client.send("PUT", PATH, body, requestKey, true), 200); });
            go.countDown(); assertEquals(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            assertEquals(1, rows("experience_matching_events", client));
            assertEquals(1, rows("experience_matching_requests", client));
        } finally { pool.shutdownNow(); }
    }

    @Test void zeroDeclarationRacingCreationNeverLeavesContradictoryState() throws Exception {
        var client = account(); var go = new CountDownLatch(1); var pool = Executors.newFixedThreadPool(2);
        try {
            var zero = pool.submit(() -> { go.await(); return save(client, 0, false, false, "TECHNOLOGY").statusCode(); });
            var create = pool.submit(() -> { go.await(); return client.create(content(), key()).statusCode(); });
            go.countDown(); int saved = zero.get(20, TimeUnit.SECONDS);
            assertTrue(saved == 200 || saved == 409);
            assertEquals(201, create.get(20, TimeUnit.SECONDS));
            state(settings(client), "TECHNOLOGY", "SELF_REPORTED", 1L);
            assertEquals(0, rows("experience_matching_zero_domains", client));
            assertEquals(saved == 200 ? 2 : 0, rows("experience_matching_events", client));
        } finally { pool.shutdownNow(); }
    }

    @Test void twoConcurrentNewExperiencesInvalidateOneZeroExactlyOnce() throws Exception {
        var client = account(); data(save(client, 0, false, false, "TECHNOLOGY"), 200);
        var go = new CountDownLatch(1); var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> { go.await(); return client.create(content(), key()).statusCode(); });
            var b = pool.submit(() -> { go.await(); return client.create(content(), key()).statusCode(); });
            go.countDown(); assertEquals(201, a.get(20, TimeUnit.SECONDS)); assertEquals(201, b.get(20, TimeUnit.SECONDS));
            state(settings(client), "TECHNOLOGY", "SELF_REPORTED", 2L);
            assertEquals(2, settings(client).get("version").asLong());
            assertEquals(2, rows("experience_matching_events", client));
        } finally { pool.shutdownNow(); }
    }

    @Test void failedExperienceEditRollsBackDomainPointerAndSettingsTogether() throws Exception {
        var client = account(); String id = create(client, "TECHNOLOGY", key()).get("id").asText();
        data(save(client, 0, false, false, "ARTS"), 200);
        var before = settings(client);
        doThrow(new IllegalStateException("synthetic revision receipt failure"))
            .when(mapper).saveRevisionReceipt(eq(id), anyString(), anyString(), eq(2L));
        assertEquals(500, move(client, id, 1, "ARTS", key()).statusCode());
        reset(mapper);
        assertEquals(before, settings(client));
        assertEquals(1, history(client, id).get("total").asInt());
        assertEquals(1, rows("experience_matching_events", client));
        data(move(client, id, 1, "ARTS", key()), 200);
        state(settings(client), "ARTS", "SELF_REPORTED", 1L);
    }

    @Test void firstSaveEventFailureRollsBackSettingsZerosAuditAndReceiptThenSameKeyCanRetry() throws Exception {
        var client = account();
        String requestKey = key();
        var body = settingsBody(0, true, true, "TECHNOLOGY", "ARTS");
        doThrow(new IllegalStateException("synthetic settings event failure"))
            .when(settingsMapper).event(eq(client.user), any(Stored.class), eq("SETTINGS_SAVED"),
                isNull(), anyString(), any(Instant.class));
        assertEquals(500, client.send("PUT", PATH, body, requestKey, true).statusCode());
        verify(settingsMapper).event(eq(client.user), any(Stored.class), eq("SETTINGS_SAVED"),
            isNull(), anyString(), any(Instant.class));
        reset(settingsMapper);
        for (String table : List.of("experience_matching_settings", "experience_matching_zero_domains",
                "experience_matching_events", "experience_matching_requests")) {
            assertEquals(0, rows(table, client), table);
        }
        var current = settings(client);
        assertEquals(0, current.get("version").asLong());
        assertFalse(current.get("useForMatching").asBoolean());
        assertFalse(current.get("displaySummary").asBoolean());
        state(current, "TECHNOLOGY", "UNDECLARED", null);
        state(current, "ARTS", "UNDECLARED", null);
        assertEquals(1, data(client.send("PUT", PATH, body, requestKey, true), 200).get("version").asLong());
        assertEquals(2, rows("experience_matching_zero_domains", client));
        assertEquals(1, rows("experience_matching_events", client));
        assertEquals(1, rows("experience_matching_requests", client));
    }

    @Test void creationInvalidationEventFailureRollsBackExperienceDeclarationVersionAndAuditTogether() throws Exception {
        var client = account();
        data(save(client, 0, true, true, "TECHNOLOGY"), 200);
        var before = settings(client);
        var timestampBefore = db.queryForObject("SELECT updated_at FROM experience_matching_settings WHERE user_id=?",
            java.sql.Timestamp.class, client.user);
        String creationKey = key();
        doThrow(new IllegalStateException("synthetic zero invalidation event failure"))
            .when(settingsMapper).event(eq(client.user), any(Stored.class), eq("ZERO_INVALIDATED"),
                eq(Category.TECHNOLOGY), anyString(), any(Instant.class));
        assertEquals(500, client.create(content(), creationKey).statusCode());
        verify(settingsMapper).event(eq(client.user), any(Stored.class), eq("ZERO_INVALIDATED"),
            eq(Category.TECHNOLOGY), anyString(), any(Instant.class));
        reset(settingsMapper);
        assertEquals(before, settings(client));
        assertEquals(timestampBefore, db.queryForObject("SELECT updated_at FROM experience_matching_settings WHERE user_id=?",
            java.sql.Timestamp.class, client.user));
        assertEquals(0, client.list().get("total").asInt());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM experiences WHERE owner_id=?", Integer.class, client.user));
        assertEquals(1, rows("experience_matching_zero_domains", client));
        assertEquals(1, rows("experience_matching_events", client));
        assertEquals(1, rows("experience_matching_requests", client));
        var created = create(client, "TECHNOLOGY", creationKey);
        assertEquals(1, created.get("version").asLong());
        state(settings(client), "TECHNOLOGY", "SELF_REPORTED", 1L);
        assertEquals(2, settings(client).get("version").asLong());
        assertEquals(0, rows("experience_matching_zero_domains", client));
        assertEquals(2, rows("experience_matching_events", client));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM experience_matching_events WHERE user_id=? AND event_kind='ZERO_INVALIDATED'",
            Integer.class, client.user));
    }

    @Test void safeVersionLimitRejectsWriteAndCreationInvalidationWithoutPartialData() throws Exception {
        var client = account(); data(save(client, 0, false, false, "TECHNOLOGY"), 200);
        db.update("UPDATE experience_matching_settings SET version=? WHERE user_id=?", MAX_VERSION, client.user);
        assertEquals(409, save(client, MAX_VERSION, false, false).statusCode());
        assertEquals(409, client.create(content(), key()).statusCode());
        assertEquals(0, client.list().get("total").asInt());
        assertEquals(MAX_VERSION, settings(client).get("version").asLong());
        state(settings(client), "TECHNOLOGY", "DECLARED_ZERO", 0L);
        assertEquals(1, rows("experience_matching_events", client));
    }

    @Test void mysqlRejectsContradictoryGrantsInvalidDomainAndUnsafeVersion() throws Exception {
        var client = account(); data(save(client, 0, false, false, "ARTS"), 200);
        assertThrows(DataAccessException.class, () -> db.update("UPDATE experience_matching_settings SET display_summary=TRUE,use_for_matching=FALSE WHERE user_id=?", client.user));
        assertThrows(DataAccessException.class, () -> db.update("UPDATE experience_matching_settings SET version=0 WHERE user_id=?", client.user));
        assertThrows(DataAccessException.class, () -> db.update("UPDATE experience_matching_settings SET version=9007199254740992 WHERE user_id=?", client.user));
        assertThrows(DataAccessException.class, () -> db.update("INSERT INTO experience_matching_zero_domains(user_id,category_code) VALUES(?,'PRIVATE_EVIDENCE')", client.user));
        assertThrows(DataAccessException.class, () -> db.update("INSERT INTO experience_matching_zero_domains(user_id,category_code) VALUES(?,'ARTS')", client.user));
    }
}
