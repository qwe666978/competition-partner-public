package com.competitionpartner;

import com.competitionpartner.modules.notification.service.NotificationService;
import java.net.*;
import java.net.http.*;
import java.sql.Connection;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real HTTP, independent sessions and MySQL. Only the two explicitly named failure tests inject a dependency fault. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000",
    "app.auth-rate-limit.logins-per-minute=1000",
    "app.auth-rate-limit.security-actions-per-minute=1000"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ModerationApiIT {
    private static final String DRAFTS="/me/competition-drafts";
    private static final String REVIEWS="/admin/competition-submissions";
    private static final String PASSWORD="Moderation-isolated-passphrase-42";
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @MockitoSpyBean NotificationService notifications;
    private final ObjectMapper json=new ObjectMapper();
    private final Set<String> emails=ConcurrentHashMap.newKeySet();

    @BeforeAll void requireDedicatedRealMySql() throws Exception {
        assertEquals("competition_partner_test",jdbc.queryForObject("SELECT DATABASE()",String.class));
        try (Connection connection=dataSource.getConnection()) {
            assertEquals("MySQL",connection.getMetaData().getDatabaseProductName());
        }
    }
    @AfterEach void cleanOnlyThisTestsAccountsAndTheirModerationFacts() {
        reset(notificationTarget());
        if (emails.isEmpty()) return;
        String names=placeholders(emails.size()); Object[] emailValues=emails.toArray();
        List<Long> ids=jdbc.queryForList("SELECT id FROM users WHERE email_normalized IN ("+names+")",Long.class,emailValues);
        if (ids.isEmpty()) { emails.clear(); return; }
        String marks=placeholders(ids.size()); Object[] values=ids.toArray();
        String scopes="SELECT id FROM competition_scopes WHERE owner_user_id IN ("+marks+")";
        jdbc.update("DELETE FROM competition_favorites WHERE user_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM competition_favorites WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("DELETE FROM notifications WHERE recipient_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM business_idempotency WHERE actor_user_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM review_events WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("DELETE FROM competition_review_tasks WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("DELETE FROM published_competition_keys WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE owner_user_id IN ("+marks+")",values);
        jdbc.update("DELETE l FROM competition_links l JOIN competition_revisions r ON r.id=l.revision_id JOIN competition_scopes s ON s.id=r.scope_id WHERE s.owner_user_id IN ("+marks+")",values);
        jdbc.update("DELETE r FROM competition_revisions r JOIN competition_scopes s ON s.id=r.scope_id WHERE s.owner_user_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM competition_scopes WHERE owner_user_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM competition_events WHERE owner_user_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM competition_series WHERE owner_user_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM local_role_provisioning WHERE user_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM user_roles WHERE user_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM user_profiles WHERE user_id IN ("+marks+")",values);
        jdbc.update("DELETE FROM users WHERE id IN ("+marks+")",values);
        emails.clear();
    }
    private static String placeholders(int count) { return String.join(",",Collections.nCopies(count,"?")); }
    private NotificationService notificationTarget() {
        // Stub the real Mockito spy, not the outer MANDATORY transaction proxy on the JUnit thread.
        return AopTestUtils.getUltimateTargetObject(notifications);
    }

    private final class Browser {
        final HttpClient client=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL))
            .connectTimeout(Duration.ofSeconds(5)).build();
        String email; long userId; String csrf;
        HttpResponse<String> send(String method,String path,Object body,boolean withCsrf,String key) throws Exception {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(30));
            if (withCsrf && csrf!=null) request.header("X-CSRF-TOKEN",csrf);
            if (key!=null) request.header("Idempotency-Key",key);
            if (body!=null) request.header("Content-Type","application/json");
            request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            return client.send(request.build(),HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> send(String method,String path,Object body,boolean csrf) throws Exception {
            return send(method,path,body,csrf,null);
        }
        void refreshCsrf() throws Exception {
            var response=send("GET","/auth/csrf",null,false);
            assertEquals(200,response.statusCode(),response.body()); csrf=data(response).get("token").asText();
        }
        void login() throws Exception {
            refreshCsrf();
            assertEquals(200,send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true).statusCode(),"Isolated test login failed");
            refreshCsrf();
        }
        JsonNode read(String id) throws Exception { return ok(send("GET",DRAFTS+"/"+id,null,false)); }
    }
    private Browser account(String... roles) throws Exception {
        var browser=new Browser(); browser.email="moderation-"+UUID.randomUUID()+"@example.invalid"; emails.add(browser.email);
        browser.refreshCsrf();
        var registration=browser.send("POST","/auth/register",Map.of("email",browser.email,"password",PASSWORD,
            "nickname","审核接口测试者（非真实用户）","ageBand","ADULT"),true);
        assertEquals(201,registration.statusCode(),"Isolated test registration failed");
        browser.userId=Long.parseLong(data(registration).get("id").asText());
        for (String role:roles) jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",browser.userId,role);
        if (roles.length>0) jdbc.update("UPDATE users SET security_version=security_version+1 WHERE id=?",browser.userId);
        browser.login(); return browser;
    }
    private Browser anotherSession(Browser owner) throws Exception {
        var browser=new Browser(); browser.email=owner.email; browser.userId=owner.userId; browser.login(); return browser;
    }
    private String key() { return UUID.randomUUID().toString(); }
    private JsonNode data(HttpResponse<String> response) { return json.readTree(response.body()).get("data"); }
    private JsonNode ok(HttpResponse<String> response) { assertEquals(200,response.statusCode(),response.body()); return data(response); }
    private void error(HttpResponse<String> response,int status,String code) {
        assertEquals(status,response.statusCode(),response.body()); assertEquals(code,json.readTree(response.body()).get("code").asText(),response.body());
    }
    private String id(JsonNode draft) { return draft.get("id").asText(); }
    private String revision(JsonNode draft) { return draft.get("revisionId").asText(); }
    private long version(JsonNode draft) { return draft.get("version").asLong(); }
    private Map<String,Object> expected(JsonNode draft) { return Map.of("expectedVersion",version(draft)); }
    private Map<String,Object> content() {
        var value=new LinkedHashMap<String,Object>();
        value.put("title","审核测试赛事，非真实赛事"); value.put("categoryCode","TECHNOLOGY");
        value.put("summary","测试说明，只用于验证流程，不是真实竞赛或官方认证。");
        value.put("eligibilityText","这是测试资格原文，不保证任何人满足真实参赛资格。");
        value.put("entryMode","TEAM"); value.put("minMembers",2); value.put("maxMembers",5);
        value.put("locationMode","ONLINE"); value.put("locationText",null);
        for (String field:List.of("registrationOpensAt","registrationClosesAt","startsAt","endsAt")) value.put(field,null);
        value.put("timeZone","Asia/Shanghai"); value.put("announcementUrl","https://example.org/test-notice");
        value.put("registrationUrl","https://signup.example.org/test-entry"); value.put("sourceObservedAt",null);
        return value;
    }
    private JsonNode create(Browser owner) throws Exception { return create(owner,"审核测试系列-"+UUID.randomUUID(),content()); }
    private JsonNode create(Browser owner,String series,Map<String,Object> value) throws Exception {
        var identity=new LinkedHashMap<String,Object>();
        identity.put("seriesName",series); identity.put("organizer","测试主办方（非真实官方）");
        identity.put("editionCode","2027"); identity.put("editionName","2027测试届"); identity.put("scopeCode","MAIN"); identity.put("scopeName",null);
        var response=owner.send("POST",DRAFTS,Map.of("identity",identity,"content",value),true);
        assertEquals(201,response.statusCode(),response.body()); return data(response);
    }
    private JsonNode ownerAction(Browser owner,JsonNode draft,String action) throws Exception {
        return ok(owner.send("POST",DRAFTS+"/"+id(draft)+"/"+action,expected(draft),true,key()));
    }
    private JsonNode submit(Browser owner,JsonNode draft) throws Exception { ownerAction(owner,draft,"submit"); return owner.read(id(draft)); }
    private JsonNode cloneDraft(Browser owner,JsonNode draft) throws Exception { ownerAction(owner,draft,"revisions"); return owner.read(id(draft)); }
    private JsonNode claim(Browser reviewer,JsonNode draft) throws Exception {
        ok(reviewer.send("POST",REVIEWS+"/"+revision(draft)+"/claim",expected(draft),true,key()));
        return ok(reviewer.send("GET",REVIEWS+"/"+revision(draft),null,false)).get("draft");
    }
    private Map<String,Object> checks() {
        return new LinkedHashMap<>(Map.of("sourceChecked",true,"eligibilityChecked",true,"rulesAndDatesChecked",true,"domainsChecked",true,"duplicatesChecked",true));
    }
    private Map<String,Object> approval(JsonNode draft) { return Map.of("expectedVersion",version(draft),"checks",checks()); }
    private JsonNode approve(Browser reviewer,JsonNode draft) throws Exception {
        return ok(reviewer.send("POST",REVIEWS+"/"+revision(draft)+"/approve",approval(draft),true,key()));
    }
    private JsonNode publish(Browser owner,Browser reviewer) throws Exception {
        var draft=submit(owner,create(owner)); claim(reviewer,draft); approve(reviewer,draft); return owner.read(id(draft));
    }
    private boolean containsScope(JsonNode items,String id) { for (JsonNode item:items) if (id.equals(item.get("id").asText())) return true; return false; }
    private boolean containsRevision(JsonNode items,String revision) { for (JsonNode item:items) if (revision.equals(item.get("revisionId").asText())) return true; return false; }
    private JsonNode publicDetail(String scope) throws Exception { return ok(new Browser().send("GET","/competitions/"+scope,null,false)); }
    private void hidden(String scope) throws Exception {
        assertEquals(404,new Browser().send("GET","/competitions/"+scope,null,false).statusCode());
        assertFalse(containsScope(ok(new Browser().send("GET","/competitions?size=50",null,false)).get("items"),scope));
    }
    private long count(String table,long owner) { return jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE "+(table.equals("notifications")?"recipient_id":"actor_user_id")+"=?",Long.class,owner); }
    private List<Map<String,Object>> frozenRevision(String revision) {
        return jdbc.queryForList("SELECT r.*,l.link_type,l.url,l.target_host FROM competition_revisions r LEFT JOIN competition_links l ON l.revision_id=r.id WHERE r.id=? ORDER BY l.link_type",Long.parseLong(revision));
    }
    private List<List<Map<String,Object>>> state(long scope) {
        return List.of(jdbc.queryForList("SELECT * FROM competition_scopes WHERE id=?",scope),
            jdbc.queryForList("SELECT * FROM competition_revisions WHERE scope_id=? ORDER BY id",scope),
            jdbc.queryForList("SELECT l.* FROM competition_links l JOIN competition_revisions r ON r.id=l.revision_id WHERE r.scope_id=? ORDER BY l.id",scope),
            jdbc.queryForList("SELECT * FROM competition_review_tasks WHERE scope_id=? ORDER BY revision_id",scope),
            jdbc.queryForList("SELECT * FROM review_events WHERE scope_id=? ORDER BY id",scope),
            jdbc.queryForList("SELECT * FROM notifications WHERE scope_id=? ORDER BY id",scope),
            jdbc.queryForList("SELECT * FROM published_competition_keys WHERE scope_id=?",scope));
    }

    @Test void anonymousAndOrdinaryUsersCannotUseReviewerCapabilities() throws Exception {
        var anonymous=new Browser(); var user=account(); var pending=submit(user,create(user));
        assertEquals(401,anonymous.send("GET",REVIEWS,null,false).statusCode());
        assertEquals(401,anonymous.send("GET","/notifications",null,false).statusCode());
        anonymous.refreshCsrf();
        assertEquals(401,anonymous.send("POST",DRAFTS+"/"+id(pending)+"/withdraw",expected(pending),true,key()).statusCode());
        assertEquals(403,user.send("GET",REVIEWS,null,false).statusCode());
        for (String action:List.of("claim","approve","reject"))
            assertEquals(403,user.send("POST",REVIEWS+"/"+revision(pending)+"/"+action,expected(pending),true,key()).statusCode());
        var moderator=account("MODERATOR");
        assertEquals(403,moderator.send("GET","/admin/users",null,false).statusCode());
    }

    @Test void ownerActionsCannotOperateOnAnotherPersonsScopeEvenAsAdministrator() throws Exception {
        var owner=account(); var other=account("ADMIN"); var draft=create(owner); var before=state(Long.parseLong(id(draft)));
        for (String action:List.of("submit","withdraw","revisions"))
            assertEquals(404,other.send("POST",DRAFTS+"/"+id(draft)+"/"+action,expected(draft),true,key()).statusCode());
        assertEquals(before,state(Long.parseLong(id(draft)))); assertEquals(0,count("notifications",other.userId));
    }

    @Test void moderatorCannotReviewTheirOwnSubmissionOrSeeItInTheQueue() throws Exception {
        var owner=account("MODERATOR","ADMIN"); var pending=submit(owner,create(owner));
        assertFalse(containsRevision(ok(owner.send("GET",REVIEWS+"?size=50",null,false)).get("items"),revision(pending)));
        assertEquals(404,owner.send("GET",REVIEWS+"/"+revision(pending),null,false).statusCode());
        var before=state(Long.parseLong(id(pending)));
        for (String action:List.of("claim","approve","reject")) {
            Object body=switch(action) {
                case "approve" -> approval(pending);
                case "reject" -> Map.of("expectedVersion",version(pending),"reason","禁止自审测试");
                default -> expected(pending);
            };
            var response=owner.send("POST",REVIEWS+"/"+revision(pending)+"/"+action,body,true,key());
            assertTrue(Set.of(403,404).contains(response.statusCode()),"Self-review "+action+" must reach object authorization and be refused");
            assertEquals(before,state(Long.parseLong(id(pending))));
        }
        assertEquals("PENDING",owner.read(id(pending)).get("reviewStatus").asText()); hidden(id(pending));
    }

    @Test void submissionCompletenessIsCheckedWithoutLeavingWorkflowFacts() throws Exception {
        var owner=account();
        for (String field:List.of("summary","eligibilityText","announcementUrl","entryMode","locationMode","offlineLocation")) {
            var value=content();
            if (field.equals("entryMode")) { value.put(field,"UNKNOWN"); value.put("minMembers",null); value.put("maxMembers",null); }
            else if (field.equals("locationMode")) value.put(field,"UNKNOWN");
            else if (field.equals("offlineLocation")) value.put("locationMode","OFFLINE");
            else value.put(field,null);
            var draft=create(owner,"完整性测试-"+UUID.randomUUID(),value); long scope=Long.parseLong(id(draft)); var before=state(scope);
            error(owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,key()),400,"SUBMISSION_INCOMPLETE");
            assertEquals(before,state(scope)); assertEquals(0,count("business_idempotency",owner.userId));
        }
        var valid=create(owner); var before=state(Long.parseLong(id(valid)));
        boolean wasEnabled=jdbc.queryForObject("SELECT enabled FROM categories WHERE code='TECHNOLOGY'",Boolean.class);
        try {
            jdbc.update("UPDATE categories SET enabled=FALSE WHERE code='TECHNOLOGY'");
            assertEquals(400,owner.send("POST",DRAFTS+"/"+id(valid)+"/submit",expected(valid),true,key()).statusCode());
            assertEquals(before,state(Long.parseLong(id(valid)))); assertEquals(0,count("business_idempotency",owner.userId));
        } finally { jdbc.update("UPDATE categories SET enabled=? WHERE code='TECHNOLOGY'",wasEnabled); }
    }

    @Test void submitCreatesOneImmutablePendingSnapshotAndReliableOwnerNotification() throws Exception {
        var owner=account(); var draft=create(owner); var pending=submit(owner,draft);
        assertEquals("PENDING",pending.get("reviewStatus").asText()); assertEquals("UNPUBLISHED",pending.get("publicationStatus").asText());
        assertEquals(1,version(pending)); assertEquals(1,pending.get("revisionNo").asInt()); assertFalse(pending.get("submittedAt").isNull());
        assertEquals(draft.get("content"),pending.get("content")); assertTrue(pending.get("sourceVerifiedAt").isNull());
        var before=state(Long.parseLong(id(draft)));
        error(owner.send("PUT",DRAFTS+"/"+id(draft),Map.of("expectedVersion",version(pending),"content",content()),true),409,"DRAFT_NOT_EDITABLE");
        assertEquals(before,state(Long.parseLong(id(draft)))); assertEquals(1,count("notifications",owner.userId));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM competition_review_tasks WHERE revision_id=?",Integer.class,Long.parseLong(revision(pending))));
        hidden(id(draft));
    }

    @Test void missingDatesRemainUnknownAndDoNotPreventAnOtherwiseCompleteSubmission() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner));
        claim(reviewer,pending); approve(reviewer,pending);
        Instant readStarted=Instant.now().truncatedTo(ChronoUnit.MICROS); var published=publicDetail(id(pending));
        Instant evaluatedAt=Instant.parse(published.get("evaluatedAt").asText());
        assertFalse(evaluatedAt.isBefore(readStarted)); assertFalse(evaluatedAt.isAfter(Instant.now()));
        for (String field:List.of("registrationOpensAt","registrationClosesAt","startsAt","endsAt")) assertTrue(published.get("content").get(field).isNull());
        assertEquals("UNKNOWN",published.get("registrationStatus").asText());
        assertFalse(published.has("registeredCount")); assertFalse(published.get("content").has("registeredCount"));
    }

    @Test void successfulSubmitReplaysExactlyWithoutDuplicatingEventsTasksOrNotifications() throws Exception {
        var owner=account(); var draft=create(owner); String requestKey=key();
        var first=owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,requestKey); var result=ok(first);
        var before=state(Long.parseLong(id(draft))); long idempotencies=count("business_idempotency",owner.userId);
        assertEquals(result,ok(owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,requestKey)));
        assertEquals(before,state(Long.parseLong(id(draft)))); assertEquals(idempotencies,count("business_idempotency",owner.userId));
        assertEquals(1,count("notifications",owner.userId));
    }

    @Test void sameIdempotencyKeyWithChangedParametersConflictsBeforeChangingState() throws Exception {
        var owner=account(); var draft=create(owner); String requestKey=key();
        ok(owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,requestKey)); var before=state(Long.parseLong(id(draft)));
        error(owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",Map.of("expectedVersion",1),true,requestKey),409,"IDEMPOTENCY_CONFLICT");
        assertEquals(before,state(Long.parseLong(id(draft))));
    }

    @Test void missingAndMalformedIdempotencyKeysNeverExecuteTheAction() throws Exception {
        var owner=account(); var draft=create(owner); var before=state(Long.parseLong(id(draft)));
        assertEquals(400,owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,null).statusCode());
        for (String invalid:List.of("short","contains/slash-but-long-enough","a".repeat(101)))
            error(owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,invalid),400,"INVALID_IDEMPOTENCY_KEY");
        assertEquals(before,state(Long.parseLong(id(draft)))); assertEquals(0,count("business_idempotency",owner.userId));
    }

    @Test void csrfAndForgedIdentityOrReviewerFieldsCannotStartWorkflowActions() throws Exception {
        var owner=account(); var draft=create(owner); var before=state(Long.parseLong(id(draft)));
        assertEquals(403,owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),false,key()).statusCode());
        for (String field:List.of("actorId","userId","role","reviewStatus","sourceVerifiedAt")) {
            var forged=new LinkedHashMap<String,Object>(expected(draft)); forged.put(field,"ADMIN");
            assertEquals(400,owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",forged,true,key()).statusCode());
        }
        assertEquals(before,state(Long.parseLong(id(draft))));
    }

    @Test void withdrawCancelsPendingTaskAndRequiresANewSnapshotBeforeEditing() throws Exception {
        var owner=account(); var draft=submit(owner,create(owner));
        var action=ownerAction(owner,draft,"withdraw"); var withdrawn=owner.read(id(draft));
        assertEquals("WITHDRAWN",action.get("reviewStatus").asText()); assertEquals(2,version(withdrawn));
        assertEquals("CANCELLED",jdbc.queryForObject("SELECT state FROM competition_review_tasks WHERE revision_id=?",String.class,Long.parseLong(revision(draft))));
        assertEquals(2,count("notifications",owner.userId));
        error(owner.send("PUT",DRAFTS+"/"+id(draft),Map.of("expectedVersion",version(withdrawn),"content",content()),true),409,"DRAFT_NOT_EDITABLE");
        var frozen=frozenRevision(revision(withdrawn)); var second=cloneDraft(owner,withdrawn);
        assertEquals("DRAFT",second.get("reviewStatus").asText()); assertEquals(2,second.get("revisionNo").asInt());
        assertEquals(3,version(second)); assertNotEquals(revision(withdrawn),revision(second));
        assertEquals(withdrawn.get("content"),second.get("content")); assertTrue(second.get("submittedAt").isNull()); assertTrue(second.get("sourceVerifiedAt").isNull());
        assertEquals(frozen,frozenRevision(revision(withdrawn)));
    }

    @Test void pendingAndDraftStatesCannotForkAdditionalDraftsOrWithdrawPrematurely() throws Exception {
        var owner=account(); var first=create(owner);
        error(owner.send("POST",DRAFTS+"/"+id(first)+"/revisions",expected(first),true,key()),409,"MODERATION_STATE_CONFLICT");
        error(owner.send("POST",DRAFTS+"/"+id(first)+"/withdraw",expected(first),true,key()),409,"MODERATION_STATE_CONFLICT");
        var pending=submit(owner,first);
        error(owner.send("POST",DRAFTS+"/"+id(first)+"/revisions",expected(pending),true,key()),409,"MODERATION_STATE_CONFLICT");
    }

    @Test void newRevisionVersionsAreMonotonicAndCannotBeOverwrittenByAnOldPage() throws Exception {
        var owner=account(); var original=create(owner); var pending=submit(owner,original); ownerAction(owner,pending,"withdraw");
        var withdrawn=owner.read(id(original)); var next=cloneDraft(owner,withdrawn); var before=state(Long.parseLong(id(next)));
        assertTrue(version(next)>version(withdrawn));
        error(owner.send("PUT",DRAFTS+"/"+id(next),Map.of("expectedVersion",version(original),"content",content()),true),409,"DRAFT_VERSION_CONFLICT");
        assertEquals(before,state(Long.parseLong(id(next))));
    }

    @Test void withdrawnAndNewRevisionActionsReplayTheirOriginalResultsWithoutForkingOrRestoringOldState() throws Exception {
        var owner=account(); var pending=submit(owner,create(owner)); String withdrawalKey=key();
        var withdrawal=ok(owner.send("POST",DRAFTS+"/"+id(pending)+"/withdraw",expected(pending),true,withdrawalKey));
        var withdrawn=owner.read(id(pending)); var afterWithdrawal=state(Long.parseLong(id(pending)));
        assertEquals(withdrawal,ok(owner.send("POST",DRAFTS+"/"+id(pending)+"/withdraw",expected(pending),true,withdrawalKey)));
        assertEquals(afterWithdrawal,state(Long.parseLong(id(pending))));

        String revisionKey=key();
        var created=ok(owner.send("POST",DRAFTS+"/"+id(withdrawn)+"/revisions",expected(withdrawn),true,revisionKey));
        var newDraft=owner.read(id(withdrawn)); var modified=content(); modified.put("title","新修订中已经保存的内容");
        ok(owner.send("PUT",DRAFTS+"/"+id(newDraft),Map.of("expectedVersion",version(newDraft),"content",modified),true));
        var beforeReplay=state(Long.parseLong(id(newDraft))); long keys=count("business_idempotency",owner.userId);
        assertEquals(created,ok(owner.send("POST",DRAFTS+"/"+id(withdrawn)+"/revisions",expected(withdrawn),true,revisionKey)));
        assertEquals(withdrawal,ok(owner.send("POST",DRAFTS+"/"+id(pending)+"/withdraw",expected(pending),true,withdrawalKey)));
        assertEquals(beforeReplay,state(Long.parseLong(id(newDraft)))); assertEquals(keys,count("business_idempotency",owner.userId));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM competition_revisions WHERE scope_id=?",Integer.class,Long.parseLong(id(newDraft))));
        assertEquals("新修订中已经保存的内容",owner.read(id(newDraft)).get("content").get("title").asText());
        assertEquals(2,count("notifications",owner.userId));
    }

    @Test void idempotencyKeysAreScopedToActorOperationAndTargetWithoutBypassingOwnership() throws Exception {
        var owner=account(); var other=account(); String requestKey=key();
        var first=create(owner); var second=create(owner); var third=create(other);
        var pendingFirst=ok(owner.send("POST",DRAFTS+"/"+id(first)+"/submit",expected(first),true,requestKey));
        ok(owner.send("POST",DRAFTS+"/"+id(second)+"/submit",expected(second),true,requestKey));
        ok(other.send("POST",DRAFTS+"/"+id(third)+"/submit",expected(third),true,requestKey));
        ok(owner.send("POST",DRAFTS+"/"+id(first)+"/withdraw",Map.of("expectedVersion",pendingFirst.get("version").asLong()),true,requestKey));
        var thirdState=state(Long.parseLong(id(third)));
        assertEquals(404,owner.send("POST",DRAFTS+"/"+id(third)+"/submit",expected(third),true,requestKey).statusCode());
        assertEquals(thirdState,state(Long.parseLong(id(third))));
        assertEquals(3,count("business_idempotency",owner.userId)); assertEquals(1,count("business_idempotency",other.userId));
        assertEquals(3,count("notifications",owner.userId)); assertEquals(1,count("notifications",other.userId));
    }

    @Test void simultaneousIdenticalSubmitRetriesCommitOneTaskEventAndNotification() throws Exception {
        var owner=account(); var second=anotherSession(owner); var draft=create(owner); String requestKey=key();
        var barrier=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var left=workers.submit(() -> { barrier.await(); return owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,requestKey); });
            var right=workers.submit(() -> { barrier.await(); return second.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,requestKey); });
            var a=left.get(45,TimeUnit.SECONDS); var b=right.get(45,TimeUnit.SECONDS);
            assertEquals(ok(a),ok(b));
            assertEquals(1,count("business_idempotency",owner.userId)); assertEquals(1,count("notifications",owner.userId));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM competition_review_tasks WHERE scope_id=?",Integer.class,Long.parseLong(id(draft))));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM review_events WHERE scope_id=? AND action='SUBMITTED'",Integer.class,Long.parseLong(id(draft))));
            assertEquals(1,version(owner.read(id(draft))));
        } finally { workers.shutdownNow(); }
    }

    @Test void unsubmittedDraftRevisionsAreInvisibleToReviewerCapabilities() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var draft=create(owner);
        var before=state(Long.parseLong(id(draft)));
        assertEquals(404,reviewer.send("POST",REVIEWS+"/"+revision(draft)+"/claim",expected(draft),true,key()).statusCode());
        assertEquals(404,reviewer.send("GET",REVIEWS+"/"+revision(draft),null,false).statusCode());
        assertEquals(before,state(Long.parseLong(id(draft))));
        assertEquals(0,count("business_idempotency",reviewer.userId)); assertEquals(0,count("notifications",reviewer.userId));
        assertFalse(containsRevision(ok(reviewer.send("GET",REVIEWS+"?size=50",null,false)).get("items"),revision(draft)));
    }

    @Test void queueContainsMinimalEligibleMetadataAndDetailsRequireAssignment() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var other=account("ADMIN"); var pending=submit(owner,create(owner));
        var queue=ok(reviewer.send("GET",REVIEWS+"?size=50",null,false)); assertTrue(containsRevision(queue.get("items"),revision(pending)));
        for (JsonNode item:queue.get("items")) if (revision(pending).equals(item.get("revisionId").asText())) {
            assertFalse(item.has("content")); assertFalse(item.has("email")); assertFalse(item.has("submittedBy")); assertFalse(item.has("eligibilityText"));
        }
        assertEquals(404,reviewer.send("GET",REVIEWS+"/"+revision(pending),null,false).statusCode());
        claim(reviewer,pending);
        assertEquals(404,other.send("GET",REVIEWS+"/"+revision(pending),null,false).statusCode());
        assertFalse(containsRevision(ok(other.send("GET",REVIEWS+"?size=50",null,false)).get("items"),revision(pending)));
        assertTrue(ok(reviewer.send("GET",REVIEWS+"/"+revision(pending),null,false)).get("assignedToMe").asBoolean());
    }

    @Test void claimIsIdempotentAndDoesNotAdvanceTheContentVersion() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); String requestKey=key();
        var result=ok(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/claim",expected(pending),true,requestKey));
        var before=state(Long.parseLong(id(pending)));
        assertEquals(result,ok(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/claim",expected(pending),true,requestKey)));
        assertEquals(before,state(Long.parseLong(id(pending)))); assertEquals(version(pending),version(owner.read(id(pending))));
        assertEquals(1,count("notifications",reviewer.userId));
    }

    @Test void simultaneousClaimsAssignExactlyOneReviewer() throws Exception {
        var owner=account(); var first=account("MODERATOR"); var second=account("MODERATOR"); var pending=submit(owner,create(owner));
        var barrier=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var a=workers.submit(() -> { barrier.await(); return first.send("POST",REVIEWS+"/"+revision(pending)+"/claim",expected(pending),true,key()); });
            var b=workers.submit(() -> { barrier.await(); return second.send("POST",REVIEWS+"/"+revision(pending)+"/claim",expected(pending),true,key()); });
            var left=a.get(45,TimeUnit.SECONDS); var right=b.get(45,TimeUnit.SECONDS);
            assertEquals(Set.of(200,409),new HashSet<>(List.of(left.statusCode(),right.statusCode())));
            error(left.statusCode()==409?left:right,409,"REVIEW_ALREADY_ASSIGNED");
            long winner=left.statusCode()==200?first.userId:second.userId;
            assertEquals(winner,jdbc.queryForObject("SELECT assignee_user_id FROM competition_review_tasks WHERE revision_id=?",Long.class,Long.parseLong(revision(pending))));
            assertEquals(1,count("notifications",first.userId)+count("notifications",second.userId));
        } finally { workers.shutdownNow(); }
    }

    @Test void unassignedOrOtherReviewersCannotDecideAnObject() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var other=account("ADMIN"); var pending=submit(owner,create(owner));
        assertEquals(404,reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",approval(pending),true,key()).statusCode());
        claim(reviewer,pending); var before=state(Long.parseLong(id(pending)));
        assertEquals(404,other.send("POST",REVIEWS+"/"+revision(pending)+"/approve",approval(pending),true,key()).statusCode());
        assertEquals(404,other.send("POST",REVIEWS+"/"+revision(pending)+"/reject",Map.of("expectedVersion",version(pending),"reason","越权测试"),true,key()).statusCode());
        assertEquals(before,state(Long.parseLong(id(pending))));
    }

    @Test void everyApprovalChecklistItemMustBeExplicitlyTrue() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); claim(reviewer,pending);
        var before=state(Long.parseLong(id(pending)));
        for (String field:checks().keySet()) for (int kind=0;kind<3;kind++) {
            var values=checks(); if (kind==0) values.put(field,false); else if (kind==1) values.put(field,null); else values.remove(field);
            assertEquals(400,reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",Map.of("expectedVersion",version(pending),"checks",values),true,key()).statusCode());
            assertEquals(before,state(Long.parseLong(id(pending))));
        }
        boolean wasEnabled=jdbc.queryForObject("SELECT enabled FROM categories WHERE code='TECHNOLOGY'",Boolean.class);
        try {
            jdbc.update("UPDATE categories SET enabled=FALSE WHERE code='TECHNOLOGY'");
            assertEquals(400,reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",approval(pending),true,key()).statusCode());
            assertEquals(before,state(Long.parseLong(id(pending))));
        } finally { jdbc.update("UPDATE categories SET enabled=? WHERE code='TECHNOLOGY'",wasEnabled); }
    }

    @Test void approvalPublishesOnlyTheSpecifiedApprovedVersionWithReliableResult() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); claim(reviewer,pending);
        var action=approve(reviewer,pending); var approved=owner.read(id(pending));
        assertEquals("APPROVED",action.get("reviewStatus").asText()); assertEquals("PUBLISHED",action.get("publicationStatus").asText());
        assertEquals(2,version(approved)); assertFalse(approved.get("sourceVerifiedAt").isNull());
        var publicData=publicDetail(id(approved)); assertEquals(revision(approved),publicData.get("revisionId").asText());
        assertEquals(approved.get("content"),publicData.get("content")); assertEquals(approved.get("sourceVerifiedAt"),publicData.get("sourceVerifiedAt"));
        assertEquals(2,count("notifications",owner.userId));
        assertEquals("DONE",jdbc.queryForObject("SELECT state FROM competition_review_tasks WHERE revision_id=?",String.class,Long.parseLong(revision(approved))));
    }

    @Test void approvalReplayDoesNotAdvanceVersionRepeatNotificationsOrRewriteAudit() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); claim(reviewer,pending); String requestKey=key();
        var first=ok(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",approval(pending),true,requestKey));
        var before=state(Long.parseLong(id(pending))); long keys=count("business_idempotency",reviewer.userId);
        assertEquals(first,ok(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",approval(pending),true,requestKey)));
        assertEquals(before,state(Long.parseLong(id(pending)))); assertEquals(keys,count("business_idempotency",reviewer.userId));
    }

    @Test void rejectionNeedsAReasonAndPreservesTheRejectedSnapshotAndLinks() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); claim(reviewer,pending); var before=state(Long.parseLong(id(pending)));
        for (String invalid:List.of("","   ","x".repeat(1001))) {
            assertEquals(400,reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/reject",Map.of("expectedVersion",version(pending),"reason",invalid),true,key()).statusCode());
            assertEquals(before,state(Long.parseLong(id(pending))));
        }
        ok(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/reject",Map.of("expectedVersion",version(pending),"reason","  请补充可靠来源，测试理由  "),true,key()));
        var rejected=owner.read(id(pending)); assertEquals("REJECTED",rejected.get("reviewStatus").asText());
        assertEquals("请补充可靠来源，测试理由",rejected.get("reviewNote").asText()); assertTrue(rejected.get("sourceVerifiedAt").isNull());
        var frozen=frozenRevision(revision(rejected)); var next=cloneDraft(owner,rejected);
        assertEquals(frozen,frozenRevision(revision(rejected))); assertEquals(rejected.get("content"),next.get("content"));
        assertTrue(next.get("reviewNote").isNull()); assertTrue(next.get("submittedAt").isNull()); hidden(id(rejected));
    }

    @Test void rejectionReplaysItsNormalizedReasonButRejectsDifferentParameters() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); claim(reviewer,pending);
        String requestKey=key();
        var first=ok(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/reject",Map.of("expectedVersion",version(pending),"reason","  请补充来源，测试理由  "),true,requestKey));
        var before=state(Long.parseLong(id(pending))); long keys=count("business_idempotency",reviewer.userId);
        assertEquals(first,ok(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/reject",Map.of("expectedVersion",version(pending),"reason","请补充来源，测试理由"),true,requestKey)));
        error(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/reject",Map.of("expectedVersion",version(pending),"reason","同键的不同理由"),true,requestKey),409,"IDEMPOTENCY_CONFLICT");
        assertEquals(before,state(Long.parseLong(id(pending)))); assertEquals(keys,count("business_idempotency",reviewer.userId));
        assertEquals("请补充来源，测试理由",owner.read(id(pending)).get("reviewNote").asText());
        assertEquals(2,count("notifications",owner.userId));
    }

    @Test void oldApprovedContentRemainsPublicWhileANewPrivateDraftIsBeingEdited() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var approved=publish(owner,reviewer);
        Instant oldReadStarted=Instant.now().truncatedTo(ChronoUnit.MICROS); var old=publicDetail(id(approved));
        Instant oldEvaluatedAt=Instant.parse(old.get("evaluatedAt").asText());
        assertFalse(oldEvaluatedAt.isBefore(oldReadStarted)); assertFalse(oldEvaluatedAt.isAfter(Instant.now()));
        var frozen=frozenRevision(revision(approved)); var draft=cloneDraft(owner,approved); var next=content(); next.put("title","尚未提交的新私有标题");
        ok(owner.send("PUT",DRAFTS+"/"+id(draft),Map.of("expectedVersion",version(draft),"content",next),true));
        Instant laterReadStarted=Instant.now().truncatedTo(ChronoUnit.MICROS); var stillPublic=publicDetail(id(approved));
        Instant laterEvaluatedAt=Instant.parse(stillPublic.get("evaluatedAt").asText());
        assertFalse(laterEvaluatedAt.isBefore(laterReadStarted)); assertFalse(laterEvaluatedAt.isAfter(Instant.now()));
        assertFalse(laterEvaluatedAt.isBefore(oldEvaluatedAt));
        // Evaluation time is per request; every other public field must remain the approved snapshot.
        assertEquals(((ObjectNode)old).deepCopy().without("evaluatedAt"),((ObjectNode)stillPublic).deepCopy().without("evaluatedAt"));
        assertEquals(revision(approved),stillPublic.get("revisionId").asText()); assertFalse(stillPublic.toString().contains("尚未提交的新私有标题"));
        assertEquals(frozen,frozenRevision(revision(approved)));
    }

    @Test void reReviewSubmissionSuspendsPublicReadsAndWithdrawalDoesNotRestoreOldApproval() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var approved=publish(owner,reviewer);
        var pending=submit(owner,cloneDraft(owner,approved)); assertEquals("SUSPENDED",pending.get("publicationStatus").asText()); hidden(id(pending));
        ownerAction(owner,pending,"withdraw"); var withdrawn=owner.read(id(pending));
        assertEquals("WITHDRAWN",withdrawn.get("reviewStatus").asText()); assertEquals("SUSPENDED",withdrawn.get("publicationStatus").asText()); hidden(id(pending));
        assertEquals(Long.parseLong(revision(approved)),jdbc.queryForObject("SELECT approved_revision_id FROM competition_scopes WHERE id=?",Long.class,Long.parseLong(id(pending))));
    }

    @Test void rejectedReReviewStaysSuspendedUntilAThirdRevisionIsApproved() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var approved=publish(owner,reviewer);
        var pending=submit(owner,cloneDraft(owner,approved)); claim(reviewer,pending);
        ok(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/reject",Map.of("expectedVersion",version(pending),"reason","测试复审驳回"),true,key()));
        var rejected=owner.read(id(pending)); assertEquals("SUSPENDED",rejected.get("publicationStatus").asText()); hidden(id(pending));
        var third=submit(owner,cloneDraft(owner,rejected)); claim(reviewer,third); approve(reviewer,third);
        var restored=publicDetail(id(third)); assertEquals(3,restored.get("revisionNo").asInt()); assertEquals(revision(third),restored.get("revisionId").asText());
        assertNotEquals(revision(approved),restored.get("revisionId").asText());
    }

    @Test void terminalOrHistoricalVersionsCannotBeApprovedAgainAsCurrentContent() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var approved=publish(owner,reviewer);
        var current=submit(owner,cloneDraft(owner,approved)); var before=state(Long.parseLong(id(current)));
        assertEquals(409,reviewer.send("POST",REVIEWS+"/"+revision(approved)+"/approve",approval(approved),true,key()).statusCode());
        assertEquals(before,state(Long.parseLong(id(current)))); assertEquals(revision(current),revision(owner.read(id(current)))); hidden(id(current));
    }

    @Test void reviewerCsrfStaleVersionsAndForgedFieldsCannotDecidePendingContent() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); claim(reviewer,pending); var before=state(Long.parseLong(id(pending)));
        assertEquals(403,reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",approval(pending),false,key()).statusCode());
        error(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",Map.of("expectedVersion",version(pending)-1,"checks",checks()),true,key()),409,"DRAFT_VERSION_CONFLICT");
        for (String field:List.of("reviewerId","actorId","assignedTo","role","sourceVerifiedAt")) {
            var body=new LinkedHashMap<String,Object>(approval(pending)); body.put(field,"ADMIN");
            assertEquals(400,reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",body,true,key()).statusCode());
        }
        assertEquals(before,state(Long.parseLong(id(pending))));
    }

    @Test void simultaneousApprovalAndWithdrawalCommitOnlyOneTerminalDecision() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); claim(reviewer,pending);
        var barrier=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var first=workers.submit(() -> { barrier.await(); return reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",approval(pending),true,key()); });
            var second=workers.submit(() -> { barrier.await(); return owner.send("POST",DRAFTS+"/"+id(pending)+"/withdraw",expected(pending),true,key()); });
            var a=first.get(45,TimeUnit.SECONDS); var b=second.get(45,TimeUnit.SECONDS);
            assertEquals(Set.of(200,409),new HashSet<>(List.of(a.statusCode(),b.statusCode())));
            var terminal=owner.read(id(pending)); assertTrue(Set.of("APPROVED","WITHDRAWN").contains(terminal.get("reviewStatus").asText()));
            assertEquals(2,version(terminal)); assertEquals(2,count("notifications",owner.userId));
            if (terminal.get("reviewStatus").asText().equals("APPROVED")) publicDetail(id(pending)); else hidden(id(pending));
        } finally { workers.shutdownNow(); }
    }

    @Test void sameNormalizedPublishedIdentityCanBeApprovedByOnlyOneOfTwoAuthors() throws Exception {
        var first=account(); var second=account(); var reviewerA=account("MODERATOR"); var reviewerB=account("MODERATOR");
        String series="Normalize-Test-"+UUID.randomUUID();
        var a=submit(first,create(first,series,content())); var b=submit(second,create(second,series.toUpperCase(Locale.ROOT),content()));
        claim(reviewerA,a); claim(reviewerB,b);
        var barrier=new CyclicBarrier(2); var workers=Executors.newFixedThreadPool(2);
        try {
            var left=workers.submit(() -> { barrier.await(); return reviewerA.send("POST",REVIEWS+"/"+revision(a)+"/approve",approval(a),true,key()); });
            var right=workers.submit(() -> { barrier.await(); return reviewerB.send("POST",REVIEWS+"/"+revision(b)+"/approve",approval(b),true,key()); });
            var x=left.get(45,TimeUnit.SECONDS); var y=right.get(45,TimeUnit.SECONDS);
            assertEquals(Set.of(200,409),new HashSet<>(List.of(x.statusCode(),y.statusCode())));
            error(x.statusCode()==409?x:y,409,"COMPETITION_DUPLICATE");
            var winner=x.statusCode()==200?a:b; var loser=x.statusCode()==200?b:a; var loserOwner=x.statusCode()==200?second:first;
            publicDetail(id(winner)); hidden(id(loser)); assertEquals("PENDING",loserOwner.read(id(loser)).get("reviewStatus").asText());
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM published_competition_keys WHERE scope_id IN (?,?)",Integer.class,Long.parseLong(id(a)),Long.parseLong(id(b))));
            assertEquals(1,count("notifications",loserOwner.userId));
        } finally { workers.shutdownNow(); }
    }

    @Test void publicDtoContainsOnlyApprovedContentWithoutOwnersOrPrivateReviewData() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var approved=publish(owner,reviewer); var response=new Browser().send("GET","/competitions/"+id(approved),null,false);
        var detail=ok(response);
        for (String field:List.of("ownerUserId","submittedBy","reviewNote","events","assigneeUserId","email","task","notifications")) assertFalse(detail.has(field),field);
        for (String field:List.of("seriesId","eventId","ownerUserId")) assertFalse(detail.get("identity").has(field),field);
        assertFalse(response.body().contains(owner.email)); assertFalse(response.body().contains(reviewer.email)); assertFalse(response.body().contains(PASSWORD));
        assertTrue(containsScope(ok(new Browser().send("GET","/competitions?size=50",null,false)).get("items"),id(approved)));
    }

    @Test void notificationsAreRecipientScopedAndFirstReadTimeIsStable() throws Exception {
        var owner=account(); var other=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); claim(reviewer,pending); approve(reviewer,pending);
        var page=ok(owner.send("GET","/notifications",null,false)); assertEquals(2,page.get("total").asLong()); assertEquals(2,page.get("unreadCount").asLong());
        JsonNode message=page.get("items").get(0); String messageId=message.get("id").asText();
        assertTrue(message.get("id").isTextual()); assertTrue(message.get("readAt").isNull());
        assertEquals("/account/competition-drafts/"+id(pending),message.get("targetPath").asText());
        assertEquals(404,other.send("PUT","/notifications/"+messageId+"/read",null,true).statusCode());
        assertEquals(403,owner.send("PUT","/notifications/"+messageId+"/read",null,false).statusCode());
        for (var body:List.of(Map.of(),Map.of("userId",other.userId,"readAt","2026-01-01T00:00:00Z")))
            error(owner.send("PUT","/notifications/"+messageId+"/read",body,true),400,"INVALID_REQUEST");
        assertEquals(page,ok(owner.send("GET","/notifications",null,false)));
        var first=ok(owner.send("PUT","/notifications/"+messageId+"/read",null,true));
        assertFalse(first.get("readAt").isNull()); assertEquals(first,ok(owner.send("PUT","/notifications/"+messageId+"/read",null,true)));
        assertEquals(1,ok(owner.send("GET","/notifications",null,false)).get("unreadCount").asLong());
        assertEquals(0,ok(other.send("GET","/notifications",null,false)).get("total").asLong());
    }

    @Test void malformedIdsAndPaginationReturnControlledErrorsInsteadOfInternalFailures() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR");
        for (String query:List.of("page=0","page=-1","size=0","size=51","page=abc","size=1.5","page=999999999999999999999999")) {
            assertEquals(400,new Browser().send("GET","/competitions?"+query,null,false).statusCode(),query);
            assertEquals(400,reviewer.send("GET",REVIEWS+"?"+query,null,false).statusCode(),query);
            assertEquals(400,owner.send("GET","/notifications?"+query,null,false).statusCode(),query);
        }
        for (String target:List.of("abc","-1","999999999999999999999999","999999999999999999")) {
            assertTrue(Set.of(400,404).contains(new Browser().send("GET","/competitions/"+target,null,false).statusCode()));
            assertTrue(Set.of(400,404).contains(reviewer.send("GET",REVIEWS+"/"+target,null,false).statusCode()));
            assertTrue(Set.of(400,404).contains(owner.send("POST",DRAFTS+"/"+target+"/submit",Map.of("expectedVersion",0),true,key()).statusCode()));
            assertTrue(Set.of(400,404).contains(owner.send("PUT","/notifications/"+target+"/read",null,true).statusCode()));
        }
    }

    @Test void invalidExpectedVersionsCannotStartTheSubmissionOrCreateWorkflowFacts() throws Exception {
        var owner=account(); var draft=create(owner); var before=state(Long.parseLong(id(draft)));
        var bodies=new ArrayList<Map<String,Object>>();
        bodies.add(Map.of());
        var explicitNull=new LinkedHashMap<String,Object>(); explicitNull.put("expectedVersion",null); bodies.add(explicitNull);
        for (Object invalid:List.of(-1,0.5,true,List.of(0))) bodies.add(Map.of("expectedVersion",invalid));
        for (var body:bodies) {
            assertEquals(400,owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",body,true,key()).statusCode());
            assertEquals(before,state(Long.parseLong(id(draft))));
        }
        assertEquals(0,count("business_idempotency",owner.userId));
    }

    @Test void revisionPointersCannotReferToAnotherScopeEvenForTheSameOwner() throws Exception {
        var owner=account(); var first=create(owner); var second=create(owner);
        long firstScope=Long.parseLong(id(first)),secondRevision=Long.parseLong(revision(second));
        var before=state(firstScope);
        assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE competition_scopes SET current_revision_id=? WHERE id=?",secondRevision,firstScope));
        assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE competition_scopes SET approved_revision_id=? WHERE id=?",secondRevision,firstScope));
        assertEquals(before,state(firstScope)); assertEquals(revision(first),revision(owner.read(id(first)))); hidden(id(first));
    }

    @Test void revokedIdentityCanStillReadPublicApprovalButCannotReadPrivateNotifications() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var approved=publish(owner,reviewer);
        jdbc.update("UPDATE users SET security_version=security_version+1 WHERE id=?",owner.userId);
        assertEquals(200,owner.send("GET","/competitions/"+id(approved),null,false).statusCode());
        assertEquals(200,owner.send("GET","/competitions",null,false).statusCode());
        assertEquals(401,owner.send("GET","/notifications",null,false).statusCode());
    }

    @Test void injectedNotificationFailureRollsBackSubmitAndDoesNotConsumeItsKey() throws Exception {
        var owner=account(); var draft=create(owner); long scope=Long.parseLong(id(draft)); var before=state(scope); String requestKey=key();
        var seen=new AtomicReference<String>();
        NotificationService target=notificationTarget();
        assertTrue(mockingDetails(target).isSpy(),"Notification fault injection must target the actual Mockito spy");
        try {
            doAnswer(call -> { seen.set(jdbc.queryForObject("SELECT review_status FROM competition_revisions WHERE id=?",String.class,Long.parseLong(revision(draft)))); throw new IllegalStateException("TEST_INJECTED_NOTIFICATION_FAILURE"); })
                .when(target).publish(eq(owner.userId),eq(scope),eq(Long.parseLong(revision(draft))),anyString());
            assertEquals(500,owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,requestKey).statusCode());
            assertEquals("PENDING",seen.get(),"Fault must occur after real transactional status update");
            assertEquals(before,state(scope)); assertEquals(0,count("business_idempotency",owner.userId));
        } finally { reset(target); }
        assertEquals("PENDING",ok(owner.send("POST",DRAFTS+"/"+id(draft)+"/submit",expected(draft),true,requestKey)).get("reviewStatus").asText());
        assertEquals(1,count("notifications",owner.userId));
    }

    @Test void injectedNotificationFailureRollsBackApprovalPointerIdentityKeyAndAudit() throws Exception {
        var owner=account(); var reviewer=account("MODERATOR"); var pending=submit(owner,create(owner)); claim(reviewer,pending);
        long scope=Long.parseLong(id(pending)); var before=state(scope); String requestKey=key(); long keys=count("business_idempotency",reviewer.userId);
        var seen=new AtomicReference<String>();
        NotificationService target=notificationTarget();
        assertTrue(mockingDetails(target).isSpy(),"Notification fault injection must target the actual Mockito spy");
        try {
            doAnswer(call -> { seen.set(jdbc.queryForObject("SELECT review_status FROM competition_revisions WHERE id=?",String.class,Long.parseLong(revision(pending)))); throw new IllegalStateException("TEST_INJECTED_NOTIFICATION_FAILURE"); })
                .when(target).publish(eq(owner.userId),eq(scope),eq(Long.parseLong(revision(pending))),anyString());
            assertEquals(500,reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",approval(pending),true,requestKey).statusCode());
            assertEquals("APPROVED",seen.get(),"Fault must occur after the real uncommitted approval update");
            assertEquals(before,state(scope)); assertEquals(keys,count("business_idempotency",reviewer.userId)); hidden(id(pending));
        } finally { reset(target); }
        ok(reviewer.send("POST",REVIEWS+"/"+revision(pending)+"/approve",approval(pending),true,requestKey)); publicDetail(id(pending));
    }
}
