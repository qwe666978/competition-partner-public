package com.competitionpartner;

import java.net.*;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.OutboundDnsResolver;
import org.springframework.http.HttpStatus;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.competitionpartner.modules.notification.service.NotificationService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real HTTP and MySQL. External DNS is explicit controlled input; no test claims real source verification. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000",
    "app.auth-rate-limit.logins-per-minute=1000",
    "app.auth-rate-limit.security-actions-per-minute=1000",
    "app.outbound-links.requests-per-minute=1000",
    "app.archive-appeals.submissions-per-minute=1000"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OutboundLinkApiIT {
    private static final String DRAFTS="/me/competition-drafts";
    private static final String REVIEWS="/admin/competition-submissions";
    private static final String PASSWORD="Outbound-isolated-passphrase-42";
    private static final Instant NOW=Instant.parse("2026-11-05T10:00:00Z");
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notificationService;
    @MockitoBean OutboundDnsResolver dns;
    private final ObjectMapper json=new ObjectMapper();
    private final Set<String> emails=ConcurrentHashMap.newKeySet();
    private Browser owner,reviewer;

    @BeforeAll void requireDedicatedRealMySql() throws Exception {
        assertEquals("competition_partner_test",jdbc.queryForObject("SELECT DATABASE()",String.class));
        try (Connection connection=dataSource.getConnection()) {
            assertEquals("MySQL",connection.getMetaData().getDatabaseProductName());
        }
    }
    @BeforeEach void freezeBusinessTime() throws Exception {
        when(clock.instant()).thenReturn(NOW);
        when(clock.millis()).thenReturn(NOW.toEpochMilli());
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(dns.resolve(anyString())).thenReturn(new InetAddress[]{InetAddress.getByAddress(new byte[]{8,8,8,8})});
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
        jdbc.update("DELETE FROM competition_archive_appeals WHERE scope_id IN ("+scopes+")",values);
        jdbc.update("DELETE FROM competition_publication_events WHERE scope_id IN ("+scopes+")",values);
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
        var browser=new Browser(); browser.email="outbound-"+UUID.randomUUID()+"@example.invalid"; emails.add(browser.email);
        browser.csrf();
        var registered=browser.send("POST","/auth/register",Map.of("email",browser.email,"password",PASSWORD,
            "nickname","离站流程测试者（非真实用户）","ageBand","ADULT"),true);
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
        value.put("announcementUrl","https://example.org/outbound-test-notice"); value.put("registrationUrl","https://signup.example.org/outbound-test-entry"); value.put("sourceObservedAt",null);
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

    private JsonNode detail(JsonNode row) throws Exception { return ok(new Browser().send("GET","/competitions/"+id(row),null,false)); }
    private JsonNode summary(JsonNode row,String type) throws Exception {
        for (JsonNode item:detail(row).get("links")) if (type.equals(item.get("type").asText())) return item;
        fail("Expected typed link summary"); return null;
    }
    private String linkId(JsonNode row,String type) {
        return jdbc.queryForObject("SELECT id FROM competition_links WHERE revision_id=? AND link_type=?",Long.class,
            Long.parseLong(row.get("revisionId").asText()),type).toString();
    }
    private HttpResponse<String> link(String id) throws Exception { return new Browser().send("GET","/competition-links/"+id,null,false); }
    private void failure(HttpResponse<String> response,int status,String code) {
        assertEquals(status,response.statusCode(),response.body());
        var body=json.readTree(response.body()); assertEquals(code,body.get("code").asText());
        assertFalse(body.has("data")); assertFalse(response.body().contains("https://"));
        assertFalse(response.body().contains("127.0.0.1")); assertTrue(response.headers().firstValue("Location").isEmpty());
    }
    private List<List<Map<String,Object>>> state(JsonNode row) {
        long scope=Long.parseLong(id(row));
        return List.of(jdbc.queryForList("SELECT * FROM competition_scopes WHERE id=?",scope),
            jdbc.queryForList("SELECT * FROM competition_revisions WHERE scope_id=? ORDER BY id",scope),
            jdbc.queryForList("SELECT l.* FROM competition_links l JOIN competition_revisions r ON r.id=l.revision_id WHERE r.scope_id=? ORDER BY l.id",scope),
            jdbc.queryForList("SELECT * FROM competition_review_tasks WHERE scope_id=? ORDER BY revision_id",scope),
            jdbc.queryForList("SELECT * FROM review_events WHERE scope_id=? ORDER BY id",scope),
            jdbc.queryForList("SELECT * FROM notifications WHERE scope_id=? ORDER BY id",scope),
            jdbc.queryForList("SELECT * FROM competition_favorites WHERE scope_id=? ORDER BY user_id",scope),
            jdbc.queryForList("SELECT * FROM business_idempotency WHERE actor_user_id IN (?,?) ORDER BY actor_user_id,operation,target_id,idempotency_key",owner.userId,reviewer.userId));
    }

    private static final String PUBLICATION="/admin/competition-publication/";
    private static final String APPEAL_REVIEW="/admin/archive-appeals/";
    private JsonNode appealTicket(JsonNode row,String text) throws Exception{return ok(appeal(row,UUID.randomUUID().toString(),appealBody(row,text)));}
    private Map<String,Object> decisionBody(JsonNode ticket,String outcome,String reason) {return Map.of("expectedArchiveVersion",ticket.get("archiveVersion").asLong(),"expectedPublicationVersion",ticket.get("archiveVersion").asLong(),"decision",outcome,"reason",reason);}
    private HttpResponse<String> decideAppeal(Browser reader,JsonNode ticket,Map<String,Object> body,String key) throws Exception{return reader.send("POST",APPEAL_REVIEW+ticket.get("id").asText()+"/decision",body,true,key);}
    @Test void appealReviewExcludesApplicantAndOriginalOperatorEvenWhenAdmin() throws Exception {
        var row=publish("独立复核权限测试");control(row,"archive");var ticket=appealTicket(row,"补充事实");var independent=account("MODERATOR");
        assertEquals(401,new Browser().send("GET","/admin/archive-appeals",null,false).statusCode());
        assertEquals(403,owner.send("GET",APPEAL_REVIEW+ticket.get("id").asText(),null,false).statusCode());
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",reviewer.userId);reviewer.login();
        failure(reviewer.send("GET",APPEAL_REVIEW+ticket.get("id").asText(),null,false),404,"NOT_FOUND");
        assertEquals(404,decideAppeal(reviewer,ticket,decisionBody(ticket,"SUPPORTED","原操作人不能处理"),UUID.randomUUID().toString()).statusCode());
        var detail=ok(independent.send("GET",APPEAL_REVIEW+ticket.get("id").asText(),null,false));assertTrue(detail.get("archiveCurrent").asBoolean());assertFalse(detail.has("applicantId"));
        assertEquals(1,ok(independent.send("GET","/admin/archive-appeals?size=1",null,false)).get("total").asInt());
        assertEquals(403,independent.send("POST",APPEAL_REVIEW+ticket.get("id").asText()+"/decision",decisionBody(ticket,"SUPPORTED","确认"),false,UUID.randomUUID().toString()).statusCode());
    }
    @Test void supportedAppealOnlyReleasesToSuspendedAndNewContentApprovalIsStillRequired() throws Exception {
        var row=publish("支持申诉测试");control(row,"archive");var ticket=appealTicket(row,"补充事实");var independent=account("MODERATOR");
        var result=ok(decideAppeal(independent,ticket,decisionBody(ticket,"SUPPORTED","独立复核支持"),UUID.randomUUID().toString()));assertEquals("SUSPENDED",result.get("publicationStatus").asText());
        assertEquals("SUPPORTED",ok(owner.send("GET",appealPath(row),null,false)).get("items").get(0).get("state").asText());
        assertEquals(404,new Browser().send("GET","/competitions/"+id(row),null,false).statusCode());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND event_key=?",Integer.class,owner.userId,"archive-appeal:"+ticket.get("id").asText()+":decided"));
        var revision=action(owner.draft(id(row)),"revisions");approve(action(revision,"submit"));assertEquals(200,new Browser().send("GET","/competitions/"+id(row),null,false).statusCode());
    }
    @Test void rejectionKeepsArchiveAndPermitsAnotherSupplementedAppeal() throws Exception {
        var row=publish("不支持申诉测试");control(row,"archive");var ticket=appealTicket(row,"初次说明");var independent=account("MODERATOR");
        ok(decideAppeal(independent,ticket,decisionBody(ticket,"REJECTED","需要补充事实"),UUID.randomUUID().toString()));assertEquals("ARCHIVED",owner.draft(id(row)).get("publicationStatus").asText());
        assertTrue(ok(owner.send("GET",appealPath(row),null,false)).get("canSubmit").asBoolean());
        assertEquals(409,appeal(row,UUID.randomUUID().toString(),appealBody(row,"初次说明")).statusCode());
        appealTicket(row,"补充新事实");assertEquals(2,ok(owner.send("GET",appealPath(row),null,false)).get("total").asInt());
    }
    @Test void changedArchiveRequiresManualNonMeritsClosureAndCannotReleaseANewerArchive() throws Exception {
        var row=publish("归档变化测试");control(row,"archive");var ticket=appealTicket(row,"初次说明");var independent=account("MODERATOR");
        assertEquals(409,decideAppeal(independent,ticket,decisionBody(ticket,"CLOSED_CHANGED","尚未变化"),UUID.randomUUID().toString()).statusCode());
        control(row,"release");control(row,"archive");
        var body=new LinkedHashMap<>(decisionBody(ticket,"SUPPORTED","旧申诉不能处理新归档"));body.put("expectedPublicationVersion",3L);
        assertEquals(409,decideAppeal(independent,ticket,body,UUID.randomUUID().toString()).statusCode());body.put("decision","CLOSED_CHANGED");
        var result=ok(decideAppeal(independent,ticket,body,UUID.randomUUID().toString()));assertEquals("CLOSED_CHANGED",result.get("state").asText());assertEquals("ARCHIVED",result.get("publicationStatus").asText());assertEquals(3,result.get("publicationVersion").asInt());
    }
    @Test void decisionReplayDoesNotRepeatNotificationsOrReleaseANewerArchive() throws Exception {
        var row=publish("复核幂等测试");control(row,"archive");var ticket=appealTicket(row,"说明");var independent=account("MODERATOR");var body=decisionBody(ticket,"SUPPORTED","支持");String key=UUID.randomUUID().toString();
        var first=ok(decideAppeal(independent,ticket,body,key));assertEquals(first,ok(decideAppeal(independent,ticket,body,key)));control(row,"archive");assertEquals(first,ok(decideAppeal(independent,ticket,body,key)));
        assertEquals("ARCHIVED",owner.draft(id(row)).get("publicationStatus").asText());var changed=new LinkedHashMap<>(body);changed.put("reason","换理由");assertEquals(409,decideAppeal(independent,ticket,changed,key).statusCode());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND event_key=?",Integer.class,owner.userId,"archive-appeal:"+ticket.get("id").asText()+":decided"));
    }
    @Test void concurrentIndependentDecisionsHaveOnlyOneWinner() throws Exception {
        var row=publish("并发复核测试");control(row,"archive");var ticket=appealTicket(row,"说明");var firstReviewer=account("MODERATOR");var secondReviewer=account("MODERATOR");
        var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var first=pool.submit(()->{gate.await();return decideAppeal(firstReviewer,ticket,decisionBody(ticket,"SUPPORTED","支持"),UUID.randomUUID().toString()).statusCode();});var second=pool.submit(()->{gate.await();return decideAppeal(secondReviewer,ticket,decisionBody(ticket,"REJECTED","不支持"),UUID.randomUUID().toString()).statusCode();});gate.countDown();var codes=new ArrayList<>(List.of(first.get(30,TimeUnit.SECONDS),second.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND event_key=?",Integer.class,owner.userId,"archive-appeal:"+ticket.get("id").asText()+":decided"));
    }
    @Test void resultNotificationFailureRollsBackReleaseEventsTicketAndBothReceipts() throws Exception {
        var row=publish("复核回滚测试");control(row,"archive");var ticket=appealTicket(row,"说明");var independent=account("MODERATOR");var before=state(row);String key=UUID.randomUUID().toString();
        NotificationService target=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(notificationService);var failOnce=new java.util.concurrent.atomic.AtomicBoolean(true);
        doAnswer(call->{if(failOnce.getAndSet(false))throw new IllegalStateException("injected appeal result failure");return call.callRealMethod();}).when(target).publishArchiveAppealResult(eq(owner.userId),eq(Long.parseLong(id(row))),anyLong(),eq(ticket.get("id").asLong()),anyString(),anyString());
        assertEquals(500,decideAppeal(independent,ticket,decisionBody(ticket,"SUPPORTED","支持"),key).statusCode());assertEquals(before,state(row));
        assertEquals("PENDING",jdbc.queryForObject("SELECT state FROM competition_archive_appeals WHERE id=?",String.class,ticket.get("id").asLong()));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM competition_publication_events WHERE scope_id=?",Integer.class,Long.parseLong(id(row))));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation IN ('ARCHIVE_APPEAL_DECIDE','PUBLICATION_RELEASED')",Integer.class,independent.userId));
        ok(decideAppeal(independent,ticket,decisionBody(ticket,"SUPPORTED","支持"),key));
    }
    @Test void manualReleaseAndAppealSupportRaceCannotApplyBothOldSnapshots() throws Exception {
        var row=publish("申诉与解除并发测试");control(row,"archive");var ticket=appealTicket(row,"说明");var independent=account("MODERATOR");var releaseBody=publicationBody(row);
        var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var first=pool.submit(()->{gate.await();return decideAppeal(independent,ticket,decisionBody(ticket,"SUPPORTED","支持"),UUID.randomUUID().toString()).statusCode();});var second=pool.submit(()->{gate.await();return reviewer.send("POST",PUBLICATION+id(row)+"/release",releaseBody,true,UUID.randomUUID().toString()).statusCode();});gate.countDown();var codes=new ArrayList<>(List.of(first.get(30,TimeUnit.SECONDS),second.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
        assertEquals("SUSPENDED",owner.draft(id(row)).get("publicationStatus").asText());assertEquals(2,publication(row).get("publicationVersion").asInt());
    }
    @Test void appealDecisionRejectsUnknownFieldsBadChoicesAndStaleSnapshots() throws Exception {
        var row=publish("复核参数测试");control(row,"archive");var ticket=appealTicket(row,"说明");var independent=account("MODERATOR");var body=new LinkedHashMap<>(decisionBody(ticket,"SUPPORTED","支持"));
        assertEquals(400,decideAppeal(independent,ticket,body,null).statusCode());body.put("decision","PUBLISHED");assertEquals(400,decideAppeal(independent,ticket,body,UUID.randomUUID().toString()).statusCode());body.put("decision","SUPPORTED");body.put("expectedPublicationVersion",0);assertEquals(409,decideAppeal(independent,ticket,body,UUID.randomUUID().toString()).statusCode());body.put("expectedPublicationVersion",1);body.put("decidedBy",owner.userId);assertEquals(400,decideAppeal(independent,ticket,body,UUID.randomUUID().toString()).statusCode());
        assertEquals(400,independent.send("GET","/admin/archive-appeals?page=1&page=2",null,false).statusCode());assertEquals(400,independent.send("GET",APPEAL_REVIEW+ticket.get("id").asText()+"?actorId=1",null,false).statusCode());
    }
    private String appealPath(JsonNode row){return DRAFTS+"/"+id(row)+"/archive-appeals";}
    private Map<String,Object> appealBody(JsonNode row,String reason) throws Exception {return Map.of("archiveVersion",publication(row).get("publicationVersion").asLong(),"reason",reason);}
    private HttpResponse<String> appeal(JsonNode row,String key,Map<String,Object> body) throws Exception {return owner.send("POST",appealPath(row),body,true,key);}
    @Test void appealSubmissionIsOwnerOnlyAndRequiresCsrf() throws Exception {
        var row=publish("申诉权限测试");control(row,"archive");var body=appealBody(row,"补充事实说明");var admin=account("ADMIN");
        assertEquals(401,new Browser().send("GET",appealPath(row),null,false).statusCode());
        for(Browser other:List.of(reviewer,admin)){failure(other.send("GET",appealPath(row),null,false),404,"NOT_FOUND");assertEquals(404,other.send("POST",appealPath(row),body,true,UUID.randomUUID().toString()).statusCode());}
        assertEquals(403,owner.send("POST",appealPath(row),body,false,UUID.randomUUID().toString()).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM competition_archive_appeals WHERE scope_id=?",Integer.class,Long.parseLong(id(row))));
    }
    @Test void appealPersistsPrivatelyAndNeverRestoresPublication() throws Exception {
        var row=publish("私有申诉测试");control(row,"archive");
        var result=ok(appeal(row,UUID.randomUUID().toString(),appealBody(row,"PRIVATE-APPEAL-TEXT")));assertEquals("PENDING",result.get("state").asText());
        var page=ok(owner.send("GET",appealPath(row),null,false));assertEquals(1,page.get("total").asInt());assertFalse(page.get("canSubmit").asBoolean());
        assertEquals("PRIVATE-APPEAL-TEXT",page.get("items").get(0).get("reason").asText());assertFalse(page.get("items").get(0).has("decidedBy"));
        assertEquals("ARCHIVED",owner.draft(id(row)).get("publicationStatus").asText());
        var publicResponse=new Browser().send("GET","/competitions/"+id(row),null,false);assertEquals(404,publicResponse.statusCode());assertFalse(publicResponse.body().contains("PRIVATE-APPEAL"));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND event_key=?",Integer.class,owner.userId,"archive-appeal:"+result.get("id").asText()+":submitted"));
    }
    @Test void appealValidationRejectsInvalidAndUnconfiguredRequests() throws Exception {
        var row=publish("申诉参数测试");var body=Map.<String,Object>of("archiveVersion",1,"reason","说明");
        assertEquals(409,appeal(row,UUID.randomUUID().toString(),body).statusCode());control(row,"archive");
        for(String reason:List.of(" ","x".repeat(2001))) assertEquals(400,appeal(row,UUID.randomUUID().toString(),Map.of("archiveVersion",1,"reason",reason)).statusCode());
        assertEquals(400,appeal(row,null,body).statusCode());
        var spoof=new LinkedHashMap<>(body);spoof.put("state","SUPPORTED");assertEquals(400,appeal(row,UUID.randomUUID().toString(),spoof).statusCode());
        for(String query:List.of("?actorId=1","?page=0","?size=51","?page=1&page=2")) assertEquals(400,owner.send("GET",appealPath(row)+query,null,false).statusCode());
        assertEquals(400,owner.send("POST",appealPath(row)+"?actorId=1",body,true,UUID.randomUUID().toString()).statusCode());
    }
    @Test void appealReplayHasOneTicketAndConflictingPayloadIsRejectedEvenAfterRelease() throws Exception {
        var row=publish("申诉重放测试");control(row,"archive");String key=UUID.randomUUID().toString();var body=appealBody(row,"相同请求说明");
        var first=ok(appeal(row,key,body));assertEquals(first,ok(appeal(row,key,body)));control(row,"release");assertEquals(first,ok(appeal(row,key,body)));
        assertEquals(409,appeal(row,key,Map.of("archiveVersion",1,"reason","改变内容")).statusCode());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM competition_archive_appeals WHERE scope_id=?",Integer.class,Long.parseLong(id(row))));assertEquals("SUSPENDED",owner.draft(id(row)).get("publicationStatus").asText());
    }
    @Test void concurrentAppealsForOneArchiveHaveOnlyOnePendingWinner() throws Exception {
        var row=publish("申诉并发测试");control(row,"archive");var body=appealBody(row,"并发申诉说明");var other=session(owner);
        var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(() -> {gate.await();return appeal(row,UUID.randomUUID().toString(),body).statusCode();});
            var second=pool.submit(() -> {gate.await();return other.send("POST",appealPath(row),body,true,UUID.randomUUID().toString()).statusCode();});gate.countDown();
            var codes=new ArrayList<>(List.of(first.get(30,TimeUnit.SECONDS),second.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);
        } finally {pool.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM competition_archive_appeals WHERE scope_id=? AND state='PENDING'",Integer.class,Long.parseLong(id(row))));
    }
    @Test void appealNotificationFailureRollsBackTicketAndIdempotency() throws Exception {
        var row=publish("申诉通知回滚测试");control(row,"archive");var body=appealBody(row,"回滚后可重试");String key=UUID.randomUUID().toString();
        // Fail the notification boundary explicitly; never predict MySQL's next auto-increment value.
        NotificationService notificationTarget=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(notificationService);
        assertTrue(mockingDetails(notificationTarget).isSpy());
        var failOnce=new java.util.concurrent.atomic.AtomicBoolean(true);
        doAnswer(call -> {if(failOnce.getAndSet(false)) throw new IllegalStateException("injected notification failure");return call.callRealMethod();})
            .when(notificationTarget).publishArchiveAppeal(eq(owner.userId),eq(Long.parseLong(id(row))),anyLong(),anyLong());
        assertEquals(500,appeal(row,key,body).statusCode());assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM competition_archive_appeals WHERE scope_id=?",Integer.class,Long.parseLong(id(row))));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='ARCHIVE_APPEAL_SUBMIT' AND idempotency_key=?",Integer.class,owner.userId,key));
        ok(appeal(row,key,body));
    }
    @Test void terminalFixtureReleasesPendingSlotButRequiresSupplementAndValidDecisionFields() throws Exception {
        var row=publish("申诉结构约束测试");control(row,"archive");var body=appealBody(row,"初次说明");long ticket=ok(appeal(row,UUID.randomUUID().toString(),body)).get("id").asLong();var independent=account("MODERATOR");
        assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE competition_archive_appeals SET state='REJECTED',decided_by=?,decided_at=CURRENT_TIMESTAMP(6) WHERE id=?",independent.userId,ticket));
        jdbc.update("UPDATE competition_archive_appeals SET state='REJECTED',decision_reason='仅SQL约束夹具，非真实复核',decided_by=?,decided_at=CURRENT_TIMESTAMP(6) WHERE id=?",independent.userId,ticket);
        assertEquals(409,appeal(row,UUID.randomUUID().toString(),body).statusCode());
        ok(appeal(row,UUID.randomUUID().toString(),Map.of("archiveVersion",1,"reason","补充新情况")));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM competition_archive_appeals WHERE scope_id=?",Integer.class,Long.parseLong(id(row))));
    }
    @Test void newArchiveVersionDoesNotReuseTheOldArchiveEligibility() throws Exception {
        var row=publish("申诉版本约束测试");control(row,"archive");var old=appealBody(row,"旧归档说明");ok(appeal(row,UUID.randomUUID().toString(),old));
        control(row,"release");control(row,"archive");assertEquals(409,appeal(row,UUID.randomUUID().toString(),old).statusCode());
        ok(appeal(row,UUID.randomUUID().toString(),appealBody(row,"新归档说明")));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM competition_archive_appeals WHERE scope_id=?",Integer.class,Long.parseLong(id(row))));
    }
    private String historyPath(JsonNode row) { return DRAFTS+"/"+id(row)+"/publication-history"; }
    @Test void ownerHistoryIsPrivateEvenFromAnotherReviewerOrAdministrator() throws Exception {
        var row=create("本人处理记录测试",v -> {});var admin=account("ADMIN");
        assertEquals(401,new Browser().send("GET",historyPath(row),null,false).statusCode());
        for(Browser other:List.of(reviewer,admin)) failure(other.send("GET",historyPath(row),null,false),404,"NOT_FOUND");
        var result=ok(owner.send("GET",historyPath(row),null,false));assertEquals(0,result.get("total").asInt());assertTrue(result.get("items").isEmpty());
    }
    @Test void ownerHistoryReturnsOrderedReasonsWithoutActorIdentityAndPaginates() throws Exception {
        var row=publish("本人记录分页测试");control(row,"archive");control(row,"release");
        var latest=ok(owner.send("GET",historyPath(row)+"?size=1",null,false));
        assertEquals(2,latest.get("total").asInt());assertEquals(1,latest.get("items").size());
        var event=latest.get("items").get(0);assertEquals(2,event.get("version").asInt());assertEquals("RELEASED",event.get("action").asText());
        assertFalse(event.has("actorId"));assertFalse(event.has("actor_id"));assertFalse(event.has("revisionId"));
        assertEquals("自动化公开管理演示，不涉及真实举报或官方核验",event.get("reason").asText());
        var first=ok(owner.send("GET",historyPath(row)+"?size=1&page=2",null,false));assertEquals(1,first.get("items").get(0).get("version").asInt());
        assertTrue(ok(owner.send("GET",historyPath(row)+"?size=1&page=3",null,false)).get("items").isEmpty());
    }
    @Test void ownerHistoryRejectsMalformedPaginationAndOperatorParameters() throws Exception {
        var row=publish("记录参数测试");
        for(String query:List.of("?page=0","?size=51","?size=0","?page=x","?actorId=1","?page=1&page=2","?size=20&size=1"))
            assertEquals(400,owner.send("GET",historyPath(row)+query,null,false).statusCode());
        assertEquals(400,owner.send("GET",DRAFTS+"/bad/publication-history",null,false).statusCode());
    }
    @Test void ownerHistoryReadsDoNotWriteOrChangePublicationState() throws Exception {
        var row=publish("记录只读测试");control(row,"archive");var before=state(row);
        for(int i=0;i<3;i++){var response=owner.send("GET",historyPath(row),null,false);ok(response);assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));}
        assertEquals(before,state(row));verifyNoInteractions(dns);
    }
    @Test void neverPublishedObjectsKeepGenericNotFoundForVisitorsAndTheirOwner() throws Exception {
        var row=create("私有不可用测试",v -> {});
        for(Browser reader:List.of(new Browser(),owner,reviewer))
            failure(reader.send("GET","/competitions/"+id(row),null,false),404,"NOT_FOUND");
        row=action(row,"submit");
        failure(new Browser().send("GET","/competitions/"+id(row),null,false),404,"NOT_FOUND");
        row=action(row,"withdraw");
        jdbc.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",Long.parseLong(id(row)));
        failure(new Browser().send("GET","/competitions/"+id(row),null,false),404,"NOT_FOUND");
        failure(new Browser().send("GET","/competitions/9223372036854775807",null,false),404,"NOT_FOUND");
    }
    @Test void publicUnavailableSummaryIsFixedAndReleaseStillNeedsNewApproval() throws Exception {
        var row=publish("公开摘要测试");var current=action(row,"revisions");
        assertEquals(200,new Browser().send("GET","/competitions/"+id(row),null,false).statusCode());
        current=action(current,"submit");
        failure(new Browser().send("GET","/competitions/"+id(row),null,false),404,"COMPETITION_SUSPENDED");
        var body=publicationBody(row);body.put("reason","PRIVATE-REPORTER-AND-EVIDENCE-DO-NOT-PUBLISH");
        ok(reviewer.send("POST",PUBLICATION+id(row)+"/archive",body,true,UUID.randomUUID().toString()));
        var response=new Browser().send("GET","/competitions/"+id(row),null,false);
        failure(response,404,"COMPETITION_ARCHIVED");
        assertEquals("赛事已归档，停止公开展示",json.readTree(response.body()).get("message").asText());
        assertFalse(response.body().contains("PRIVATE-REPORTER"));assertFalse(response.body().contains("公开摘要测试"));
        assertFalse(response.body().contains(owner.email));
        control(row,"release");
        failure(new Browser().send("GET","/competitions/"+id(row),null,false),404,"COMPETITION_SUSPENDED");
        current=action(owner.draft(id(row)),"revisions");approve(action(current,"submit"));
        assertEquals(200,new Browser().send("GET","/competitions/"+id(row),null,false).statusCode());
    }
    @Test void repeatedSummaryReadsHaveNoBusinessSideEffectsOrDnsRequests() throws Exception {
        var row=publish("只读摘要测试");control(row,"archive");var before=state(row);
        for(int attempt=0;attempt<3;attempt++) {
            var response=new Browser().send("GET","/competitions/"+id(row),null,false);
            failure(response,404,"COMPETITION_ARCHIVED");
            assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        }
        assertEquals(before,state(row));verifyNoInteractions(dns);
    }
    private JsonNode publication(JsonNode row) throws Exception { return ok(reviewer.send("GET",PUBLICATION+id(row),null,false)); }
    private Map<String,Object> publicationBody(JsonNode row) throws Exception {
        var d=publication(row);var b=new LinkedHashMap<String,Object>();b.put("expectedPublicationVersion",d.get("publicationVersion").asLong());
        b.put("expectedRevisionId",d.get("currentRevisionId").asText());b.put("expectedContentVersion",d.get("contentVersion").asLong());b.put("reason","自动化公开管理演示，不涉及真实举报或官方核验");return b;
    }
    private JsonNode control(JsonNode row,String action) throws Exception { return ok(reviewer.send("POST",PUBLICATION+id(row)+"/"+action,publicationBody(row),true,UUID.randomUUID().toString())); }
    @Test void archiveHidesPublicSearchFavoritesAndBothSourceLinks() throws Exception {
        String marker=tag();var row=publish(marker);String notice=linkId(row,"ANNOUNCEMENT"),registration=linkId(row,"REGISTRATION");
        ok(owner.send("PUT","/me/competition-favorites/"+id(row),null,true));control(row,"archive");
        assertEquals(404,new Browser().send("GET","/competitions/"+id(row),null,false).statusCode());assertEquals(404,link(notice).statusCode());assertEquals(404,link(registration).statusCode());
        assertEquals(0,ok(new Browser().send("GET","/competitions?q="+marker,null,false)).get("total").asInt());
        var favorite=ok(owner.send("GET","/me/competition-favorites",null,false)).get("items").get(0);assertFalse(favorite.get("available").asBoolean());assertTrue(favorite.get("competition").isNull());
        assertEquals("ARCHIVED",owner.draft(id(row)).get("publicationStatus").asText());
    }
    @Test void releaseRequiresFreshSubmissionAndIndependentApproval() throws Exception {
        var row=publish(tag());control(row,"archive");control(row,"release");
        assertEquals("SUSPENDED",owner.draft(id(row)).get("publicationStatus").asText());assertEquals(404,new Browser().send("GET","/competitions/"+id(row),null,false).statusCode());
        row=action(row,"revisions");row=approve(action(row,"submit"));assertEquals("PUBLISHED",detail(row).has("id")?owner.draft(id(row)).get("publicationStatus").asText():"missing");
        var history=publication(row).get("events");assertEquals(2,history.size());assertEquals("ARCHIVED",history.get(0).get("action").asText());assertEquals("SUSPENDED",history.get(1).get("toStatus").asText());
    }
    @Test void archivingPendingReviewCancelsTaskAndCannotBeUndoneByOwnerSubmit() throws Exception {
        var row=publish(tag());row=action(action(row,"revisions"),"submit");control(row,"archive");
        var frozen=owner.draft(id(row));assertEquals("WITHDRAWN",frozen.get("reviewStatus").asText());assertEquals("CANCELLED",jdbc.queryForObject("SELECT state FROM competition_review_tasks WHERE revision_id=?",String.class,frozen.get("revisionId").asLong()));
        assertEquals(409,reviewer.send("POST","/admin/competition-submissions/"+frozen.get("revisionId").asText()+"/claim",expected(frozen),true,key()).statusCode());
        var prepared=action(frozen,"revisions");assertEquals(409,owner.send("POST",DRAFTS+"/"+id(row)+"/submit",expected(prepared),true,key()).statusCode());
        assertEquals("ARCHIVED",owner.draft(id(row)).get("publicationStatus").asText());control(row,"release");
        prepared=approve(action(prepared,"submit"));assertEquals("PUBLISHED",owner.draft(id(prepared)).get("publicationStatus").asText());
    }
    private String key(){return UUID.randomUUID().toString();}
    @Test void publicationPermissionAndOwnContentBoundaryAreServerEnforced() throws Exception {
        var row=publish(tag());var b=publicationBody(row);
        assertEquals(401,new Browser().send("GET",PUBLICATION+id(row),null,false).statusCode());
        assertEquals(403,owner.send("GET",PUBLICATION+id(row),null,false).statusCode());
        assertEquals(403,reviewer.send("POST",PUBLICATION+id(row)+"/archive",b,false,key()).statusCode());
        jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,'MODERATOR')",owner.userId);owner.login();
        assertEquals(404,owner.send("GET",PUBLICATION+id(row),null,false).statusCode());assertEquals(404,owner.send("POST",PUBLICATION+id(row)+"/archive",b,true,key()).statusCode());
        assertEquals("PUBLISHED",owner.draft(id(row)).get("publicationStatus").asText());
    }
    @Test void publicationInputKeysAndVersionsAreValidated() throws Exception {
        var row=publish(tag());var b=publicationBody(row);String path=PUBLICATION+id(row)+"/archive";
        assertEquals(400,reviewer.send("POST",path,b,true,null).statusCode());b.put("reason"," ");assertEquals(400,reviewer.send("POST",path,b,true,key()).statusCode());
        b.put("reason","x".repeat(801));assertEquals(400,reviewer.send("POST",path,b,true,key()).statusCode());b.put("reason","测试说明");
        b.put("actorId",owner.userId);assertEquals(400,reviewer.send("POST",path,b,true,key()).statusCode());b.remove("actorId");
        b.put("expectedPublicationVersion",99);assertEquals(409,reviewer.send("POST",path,b,true,key()).statusCode());
        assertEquals(400,reviewer.send("GET",PUBLICATION+"0",null,false).statusCode());assertEquals(400,reviewer.send("GET","/admin/competition-publication?page=0",null,false).statusCode());
    }
    @Test void staleCurrentRevisionCannotBeArchivedFromAnOldManagementPage() throws Exception {
        var row=publish(tag());var b=publicationBody(row);action(row,"revisions");
        assertEquals(409,reviewer.send("POST",PUBLICATION+id(row)+"/archive",b,true,key()).statusCode());
        assertEquals("PUBLISHED",owner.draft(id(row)).get("publicationStatus").asText());
    }
    @Test void publicationReplayDoesNotDuplicateOrResurrectAnEarlierState() throws Exception {
        var row=publish(tag());var b=publicationBody(row);String k=key(),path=PUBLICATION+id(row)+"/archive";
        var first=ok(reviewer.send("POST",path,b,true,k));assertEquals(first,ok(reviewer.send("POST",path,b,true,k)));
        assertEquals(1,publication(row).get("events").size());control(row,"release");
        assertEquals(first,ok(reviewer.send("POST",path,b,true,k)));assertEquals("SUSPENDED",owner.draft(id(row)).get("publicationStatus").asText());
        b.put("reason","另一请求");assertEquals(409,reviewer.send("POST",path,b,true,k).statusCode());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=? AND kind IN ('COMPETITION_ARCHIVED','COMPETITION_RELEASED')",Long.class,Long.parseLong(id(row))));
    }
    @Test void concurrentPublicationArchivesHaveOneWinner() throws Exception {
        var row=publish(tag());var other=account("MODERATOR");var b=publicationBody(row);String path=PUBLICATION+id(row)+"/archive";var pool=Executors.newFixedThreadPool(2);
        try{var start=new CountDownLatch(1);var a=pool.submit(() -> {start.await();return reviewer.send("POST",path,b,true,key());});var c=pool.submit(() -> {start.await();return other.send("POST",path,b,true,key());});start.countDown();var statuses=List.of(a.get(20,TimeUnit.SECONDS).statusCode(),c.get(20,TimeUnit.SECONDS).statusCode());assertEquals(1,Collections.frequency(statuses,200));assertEquals(1,Collections.frequency(statuses,409));}finally{pool.shutdownNow();}
        assertEquals(1,publication(row).get("events").size());
    }
    @Test void publicationNotificationFailureRollsBackAllControlFacts() throws Exception {
        var row=publish(tag());var b=publicationBody(row);String k=key();long scope=Long.parseLong(id(row));
        jdbc.update("INSERT INTO notifications(recipient_id,event_key,kind,scope_id,revision_id,title,body,target_path) VALUES(?,?,'COMPETITION_ARCHIVED',?,?,'故障注入','占用事件键','/account/competition-drafts/1')",owner.userId,"publication:"+scope+":1",scope,row.get("revisionId").asLong());
        assertEquals(500,reviewer.send("POST",PUBLICATION+id(row)+"/archive",b,true,k).statusCode());assertEquals("PUBLISHED",owner.draft(id(row)).get("publicationStatus").asText());
        assertEquals(0,publication(row).get("events").size());assertEquals(0,publication(row).get("publicationVersion").asLong());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE operation='PUBLICATION_ARCHIVED' AND target_id=?",Long.class,scope));
        jdbc.update("DELETE FROM notifications WHERE recipient_id=? AND event_key=?",owner.userId,"publication:"+scope+":1");ok(reviewer.send("POST",PUBLICATION+id(row)+"/archive",b,true,k));
    }
    @Test void archiveAndApprovalRaceCannotPublishAnArchivedScope() throws Exception {
        var row=publish(tag());row=action(action(row,"revisions"),"submit");String revision=row.get("revisionId").asText();
        ok(reviewer.send("POST","/admin/competition-submissions/"+revision+"/claim",expected(row),true,key()));
        var b=publicationBody(row);String path=PUBLICATION+id(row)+"/archive";
        var approval=Map.of("expectedVersion",row.get("version").asLong(),"checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"rulesAndDatesChecked",true,"domainsChecked",true,"duplicatesChecked",true));
        var pool=Executors.newFixedThreadPool(2);try{var start=new CountDownLatch(1);var a=pool.submit(() -> {start.await();return reviewer.send("POST",path,b,true,key());});var c=pool.submit(() -> {start.await();return reviewer.send("POST","/admin/competition-submissions/"+revision+"/approve",approval,true,key());});start.countDown();var statuses=List.of(a.get(20,TimeUnit.SECONDS).statusCode(),c.get(20,TimeUnit.SECONDS).statusCode());assertEquals(1,Collections.frequency(statuses,200));assertEquals(1,Collections.frequency(statuses,409));}finally{pool.shutdownNow();}
        var current=owner.draft(id(row));assertTrue(Set.of("PUBLISHED","ARCHIVED").contains(current.get("publicationStatus").asText()));
        assertEquals("ARCHIVED".equals(current.get("publicationStatus").asText())?"WITHDRAWN":"APPROVED",current.get("reviewStatus").asText());
    }
    @Test void archiveDuringDnsWaitPreventsTheLateLinkFromEscaping() throws Exception {
        var row=publish(tag());String id=linkId(row,"REGISTRATION");var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(dns.resolve(anyString())).thenAnswer(inv -> {entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return new InetAddress[]{InetAddress.getByAddress(new byte[]{8,8,8,8})};});
        var pool=Executors.newSingleThreadExecutor();try{var pending=pool.submit(() -> link(id));assertTrue(entered.await(5,TimeUnit.SECONDS));control(row,"archive");release.countDown();assertEquals(404,pending.get(15,TimeUnit.SECONDS).statusCode());}finally{release.countDown();pool.shutdownNow();}
    }
    @Test void absentProgressIsNotInferredFromPastDates() throws Exception {
        var row=publish(tag(),c -> {c.put("startsAt",NOW.minusSeconds(7200).toString());c.put("endsAt",NOW.minusSeconds(3600).toString());});
        assertEquals("UNREPORTED",detail(row).get("content").get("eventProgress").asText());
        assertEquals("OPEN",detail(row).get("registrationStatus").asText());
    }
    @Test void allRecordedProgressValuesSurvivePublicProjectionAndFavorites() throws Exception {
        for(String progress:List.of("SCHEDULED","ONGOING","ENDED","CANCELLED")) {
            String marker=tag();var row=publish(marker,c -> c.put("eventProgress",progress));
            assertEquals(progress,detail(row).get("content").get("eventProgress").asText());
            assertEquals("OPEN",detail(row).get("registrationStatus").asText());
            var page=ok(new Browser().send("GET","/competitions?q="+marker,null,false));
            assertEquals(progress,page.get("items").get(0).get("eventProgress").asText());
            ok(owner.send("PUT","/me/competition-favorites/"+id(row),null,true));
            var favorites=ok(owner.send("GET","/me/competition-favorites",null,false));
            boolean found=false;for(var item:favorites.get("items")) if(id(row).equals(item.get("id").asText())) {assertEquals(progress,item.get("competition").get("eventProgress").asText());found=true;}assertTrue(found);
        }
    }
    @Test void progressOmissionPreservesAndExplicitUnreportedClears() throws Exception {
        var row=create(tag(),c -> c.put("eventProgress","CANCELLED"));var c=content(tag());String path=DRAFTS+"/"+id(row);
        row=ok(owner.send("PUT",path,Map.of("expectedVersion",row.get("version").asLong(),"content",c),true));
        assertEquals("CANCELLED",row.get("content").get("eventProgress").asText());
        c.put("eventProgress","INVALID");assertEquals(400,owner.send("PUT",path,Map.of("expectedVersion",row.get("version").asLong(),"content",c),true).statusCode());
        c.put("eventProgress","UNREPORTED");row=ok(owner.send("PUT",path,Map.of("expectedVersion",row.get("version").asLong(),"content",c),true));
        assertEquals("UNREPORTED",row.get("content").get("eventProgress").asText());
    }
    @Test void progressCorrectionsAreCopiedAndRequireReviewBeforePublication() throws Exception {
        var row=publish(tag(),c -> c.put("eventProgress","CANCELLED"));row=action(row,"revisions");
        assertEquals("CANCELLED",row.get("content").get("eventProgress").asText());
        var c=content(tag());c.put("eventProgress","SCHEDULED");row=ok(owner.send("PUT",DRAFTS+"/"+id(row),Map.of("expectedVersion",row.get("version").asLong(),"content",c),true));
        assertEquals("CANCELLED",detail(row).get("content").get("eventProgress").asText());
        row=action(row,"submit");assertEquals(404,new Browser().send("GET","/competitions/"+id(row),null,false).statusCode());
        row=approve(row);assertEquals("SCHEDULED",detail(row).get("content").get("eventProgress").asText());
    }
    @Test void suspensionIsConsistentInDetailSearchFavoritesAndLinkTarget() throws Exception {
        String marker=tag();var row=publish(marker,c -> c.put("registrationSuspension","SUSPENDED"));
        assertEquals("SUSPENDED",detail(row).get("registrationStatus").asText());
        assertEquals("SUSPENDED",ok(link(linkId(row,"REGISTRATION"))).get("registrationStatus").asText());
        var list=ok(new Browser().send("GET","/competitions?q="+marker+"&registrationStatus=SUSPENDED",null,false));
        assertEquals(1,list.get("total").asInt());assertEquals("SUSPENDED",list.get("items").get(0).get("registrationStatus").asText());
        assertEquals(0,ok(new Browser().send("GET","/competitions?q="+marker+"&registrationStatus=OPEN",null,false)).get("total").asInt());
        ok(owner.send("PUT","/me/competition-favorites/"+id(row),null,true));
        var favorites=ok(owner.send("GET","/me/competition-favorites",null,false));
        assertEquals("SUSPENDED",favorites.get("items").get(0).get("competition").get("registrationStatus").asText());
    }
    @Test void legacyUpdatePreservesPauseUntilExplicitRemovalAndRejectsUnknownValue() throws Exception {
        var row=create(tag(),c -> c.put("registrationSuspension","SUSPENDED"));
        var replacement=content(tag());String path=DRAFTS+"/"+id(row);
        var updated=ok(owner.send("PUT",path,Map.of("expectedVersion",row.get("version").asLong(),"content",replacement),true));
        assertEquals("SUSPENDED",updated.get("content").get("registrationSuspension").asText());
        replacement.put("registrationSuspension","INVALID");
        assertEquals(400,owner.send("PUT",path,Map.of("expectedVersion",updated.get("version").asLong(),"content",replacement),true).statusCode());
        replacement.put("registrationSuspension","UNREPORTED");
        updated=ok(owner.send("PUT",path,Map.of("expectedVersion",updated.get("version").asLong(),"content",replacement),true));
        assertEquals("UNREPORTED",updated.get("content").get("registrationSuspension").asText());
    }
    @Test void pauseAndRemovalRequireNewApprovedRevisionAndClonePreservesFlag() throws Exception {
        var row=publish(tag());assertEquals("OPEN",detail(row).get("registrationStatus").asText());
        row=action(row,"revisions");var c=content(tag());c.put("registrationSuspension","SUSPENDED");
        row=ok(owner.send("PUT",DRAFTS+"/"+id(row),Map.of("expectedVersion",row.get("version").asLong(),"content",c),true));
        assertEquals("OPEN",detail(row).get("registrationStatus").asText());
        row=action(row,"submit");assertEquals(404,new Browser().send("GET","/competitions/"+id(row),null,false).statusCode());
        row=approve(row);assertEquals("SUSPENDED",detail(row).get("registrationStatus").asText());
        row=action(row,"revisions");assertEquals("SUSPENDED",row.get("content").get("registrationSuspension").asText());
        c.put("registrationSuspension","UNREPORTED");
        row=ok(owner.send("PUT",DRAFTS+"/"+id(row),Map.of("expectedVersion",row.get("version").asLong(),"content",c),true));
        row=approve(action(row,"submit"));assertEquals("OPEN",detail(row).get("registrationStatus").asText());
    }
    @Test void suspensionTakesPriorityOverUnknownAndExpiredDates() throws Exception {
        var unknown=publish(tag(),c -> {c.put("registrationSuspension","SUSPENDED");c.put("registrationOpensAt",null);c.put("registrationClosesAt",null);});
        assertEquals("SUSPENDED",detail(unknown).get("registrationStatus").asText());
        var closed=publish(tag(),c -> {c.put("registrationSuspension","SUSPENDED");c.put("registrationOpensAt",NOW.minusSeconds(7200).toString());c.put("registrationClosesAt",NOW.minusSeconds(3600).toString());});
        assertEquals("SUSPENDED",detail(closed).get("registrationStatus").asText());
    }
    @Test void approvedDetailOffersStableTypedLinkIdsWithoutDnsOrPersonalWorkflowData() throws Exception {
        var row=publish(tag()); var value=detail(row); var links=value.get("links");
        assertEquals(2,links.size()); var types=new HashSet<String>();
        for (JsonNode item:links) {
            types.add(item.get("type").asText()); assertTrue(item.get("id").isTextual());
            assertEquals(linkId(row,item.get("type").asText()),id(item));
            assertEquals(item.get("asciiHost").asText(),item.get("unicodeHost").asText());
            assertEquals(jdbc.queryForObject("SELECT url FROM competition_links WHERE id=?",String.class,Long.parseLong(id(item))),item.get("url").asText());
            for (String forbidden:List.of("ownerUserId","submittedBy","reviewNote","checks","assigneeUserId")) assertFalse(item.has(forbidden));
        }
        assertEquals(Set.of("ANNOUNCEMENT","REGISTRATION"),types); verifyNoInteractions(dns);
    }
    @Test void approvedCopyAddressesRemainAvailableWhenDnsIsUnavailableAndAreNotRedirects()throws Exception{
        var row=publish(tag());
        when(dns.resolve(anyString())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"LINK_VERIFICATION_UNAVAILABLE","合成DNS不可用"));
        var response=new Browser().send("GET","/competitions/"+id(row),null,false);
        var value=ok(response);assertTrue(response.headers().firstValue("location").isEmpty());
        assertEquals(2,value.get("links").size());
        for(var item:value.get("links"))assertEquals(jdbc.queryForObject("SELECT url FROM competition_links WHERE id=?",String.class,Long.parseLong(id(item))),item.get("url").asText());
        verifyNoInteractions(dns);
    }
    @Test void anonymousReadersResolveBothApprovedLinkTypesAsJsonWithoutRedirect() throws Exception {
        var row=publish(tag());
        for (String type:List.of("ANNOUNCEMENT","REGISTRATION")) {
            String link=linkId(row,type); var response=link(link); var target=ok(response);
            assertEquals(link,id(target)); assertEquals(id(row),target.get("scopeId").asText());
            assertEquals(row.get("revisionId").asText(),target.get("revisionId").asText()); assertEquals(type,target.get("type").asText());
            String host=type.equals("ANNOUNCEMENT")?"example.org":"signup.example.org";
            assertEquals(host,target.get("asciiHost").asText()); assertEquals(host,target.get("unicodeHost").asText());
            assertTrue(target.get("url").asText().startsWith("https://"+host+"/"));
            assertEquals(NOW.toString(),target.get("evaluatedAt").asText()); assertEquals("OPEN",target.get("registrationStatus").asText());
            assertEquals(row.get("sourceVerifiedAt"),target.get("sourceVerifiedAt"));
            assertTrue(response.headers().firstValue("Location").isEmpty()); assertTrue(response.headers().firstValue("Content-Type").orElse("").contains("application/json"));
        }
        verify(dns).resolve("example.org"); verify(dns).resolve("signup.example.org");
    }
    @Test void linkReadsKeepAllBusinessFactsUnchangedAndDoNotCreateRegistrationClaims() throws Exception {
        var row=publish(tag()); var before=state(row); String id=linkId(row,"REGISTRATION");
        var first=ok(link(id)); ok(link(id)); assertEquals(before,state(row));
        for (String field:List.of("registeredCount","registrationSucceeded","joinedCount","ownerUserId","reviewNote","notifications","passwordHash")) assertFalse(first.has(field));
    }
    @Test void privateAndPendingLinksAreHiddenEvenFromTheirOwnerAndAdministrator() throws Exception {
        var draft=create(tag(),value -> {}); var administrator=account("ADMIN");
        for (Browser reader:List.of(new Browser(),owner,administrator)) for (String type:List.of("ANNOUNCEMENT","REGISTRATION"))
            failure(reader.send("GET","/competition-links/"+linkId(draft,type),null,false),404,"LINK_UNAVAILABLE");
        var pending=action(draft,"submit");
        for (String type:List.of("ANNOUNCEMENT","REGISTRATION")) failure(link(linkId(pending,type)),404,"LINK_UNAVAILABLE");
        verifyNoInteractions(dns);
    }
    @Test void absentUnconfiguredOrMalformedLinkIdsCannotExposeOrFetchTargets() throws Exception {
        for (String id:List.of("0","-1","1.5","text","9223372036854775808")) failure(link(id),400,"INVALID_REQUEST");
        failure(link("9223372036854775807"),404,"LINK_UNAVAILABLE"); verifyNoInteractions(dns);
    }
    @Test void arbitraryTargetQueryParametersAreRejectedBeforeAnyDnsLookup() throws Exception {
        var row=publish(tag()); String id=linkId(row,"ANNOUNCEMENT");
        for (String query:List.of("?url=https%3A%2F%2Fevil.example.org","?next=%2F%2Fevil.example.org","?redirect=http%3A%2F%2F127.0.0.1","?target=data%3Atext%2Fhtml","?expectedRevisionId=1"))
            failure(link(id+query),400,"INVALID_REQUEST");
        verifyNoInteractions(dns);
    }
    @Test void newPrivateDraftKeepsOldApprovedLinkAndDoesNotExposeTheNewOne() throws Exception {
        var row=publish(tag()); String old=linkId(row,"ANNOUNCEMENT"); var draft=action(row,"revisions");
        String next=linkId(draft,"ANNOUNCEMENT"); assertNotEquals(old,next); assertEquals(old,id(ok(link(old))));
        failure(link(next),404,"LINK_UNAVAILABLE"); assertEquals(old,id(summary(row,"ANNOUNCEMENT")));
    }
    @Test void reReviewSuspensionAndWithdrawalNeverReenableHistoricalLinks() throws Exception {
        var row=publish(tag()); String old=linkId(row,"ANNOUNCEMENT"); var draft=action(row,"revisions");
        var pending=action(draft,"submit"); failure(link(old),404,"LINK_UNAVAILABLE");
        action(pending,"withdraw"); failure(link(old),404,"LINK_UNAVAILABLE"); verifyNoInteractions(dns);
    }
    @Test void rejectionKeepsHistoricalLinksHiddenAndReapprovalOnlyEnablesTheNewIds() throws Exception {
        var row=publish(tag()); String old=linkId(row,"ANNOUNCEMENT"); var pending=action(action(row,"revisions"),"submit");
        String review=REVIEWS+"/"+pending.get("revisionId").asText();
        ok(reviewer.send("POST",review+"/claim",expected(pending),true,UUID.randomUUID().toString()));
        ok(reviewer.send("POST",review+"/reject",Map.of("expectedVersion",pending.get("version").asLong(),"reason","自动化测试驳回，不是真实审核结论"),true,UUID.randomUUID().toString()));
        failure(link(old),404,"LINK_UNAVAILABLE"); var draft=action(owner.draft(id(row)),"revisions");
        var approved=approve(action(draft,"submit")); String latest=linkId(approved,"ANNOUNCEMENT");
        failure(link(old),404,"LINK_UNAVAILABLE"); assertEquals(latest,id(ok(link(latest))));
    }
    @Test void archivedScopeHasNoNavigableLinkOrPublicDetail() throws Exception {
        var row=publish(tag()); String id=linkId(row,"ANNOUNCEMENT");
        jdbc.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",Long.parseLong(id(row)));
        failure(link(id),404,"LINK_UNAVAILABLE"); assertEquals(404,new Browser().send("GET","/competitions/"+id(row),null,false).statusCode()); verifyNoInteractions(dns);
    }
    @Test void revokedSessionMayReadAnApprovedPublicLinkButNotPrivateAccountData() throws Exception {
        var row=publish(tag()); jdbc.update("UPDATE users SET security_version=security_version+1 WHERE id=?",owner.userId);
        assertEquals(200,owner.send("GET","/competition-links/"+linkId(row,"ANNOUNCEMENT"),null,false).statusCode());
        assertEquals(401,owner.send("GET","/me",null,false).statusCode());
    }
    @Test void everyResolvedAddressMustBePublicIncludingAllIpv4AndIpv6Answers() throws Exception {
        var row=publish(tag()); String id=linkId(row,"ANNOUNCEMENT");
        when(dns.resolve(anyString())).thenReturn(new InetAddress[]{InetAddress.getByName("8.8.8.8"),InetAddress.getByName("2606:4700:4700::1111")});
        assertEquals(200,link(id).statusCode());
        for (String address:List.of("127.0.0.1","10.0.0.1","100.64.0.1","169.254.169.254","192.168.1.1","198.51.100.1","::1","fc00::1","2001:db8::1")) {
            when(dns.resolve(anyString())).thenReturn(new InetAddress[]{InetAddress.getByName("8.8.8.8"),InetAddress.getByName(address)});
            failure(link(id),409,"LINK_TARGET_BLOCKED");
        }
    }
    @Test void dnsResultsAreRecheckedOnEachConfirmationRatherThanCachedAsAnApproval() throws Exception {
        var row=publish(tag()); String id=linkId(row,"ANNOUNCEMENT");
        when(dns.resolve("example.org")).thenReturn(new InetAddress[]{InetAddress.getByName("8.8.8.8")},new InetAddress[]{InetAddress.getByName("127.0.0.1")});
        assertEquals(200,link(id).statusCode()); failure(link(id),409,"LINK_TARGET_BLOCKED"); verify(dns,times(2)).resolve("example.org");
    }
    @Test void emptyOrUnavailableDnsDoesNotReturnAnUnverifiedUrl() throws Exception {
        var row=publish(tag()); String id=linkId(row,"ANNOUNCEMENT");
        when(dns.resolve(anyString())).thenReturn(new InetAddress[0]); failure(link(id),503,"LINK_VERIFICATION_UNAVAILABLE");
        when(dns.resolve(anyString())).thenReturn(null); failure(link(id),503,"LINK_VERIFICATION_UNAVAILABLE");
        when(dns.resolve(anyString())).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"LINK_VERIFICATION_UNAVAILABLE","域名暂时无法核实"));
        failure(link(id),503,"LINK_VERIFICATION_UNAVAILABLE");
    }
    @Test void storedUnsafeProtocolsCredentialsIpAndControlSequencesAreBlockedBeforeDns() throws Exception {
        var row=publish(tag()); String id=linkId(row,"ANNOUNCEMENT");
        for (String url:List.of("javascript:alert(1)","data:text/html,hello","file:///etc/passwd","//example.org/path","http://127.0.0.1/","http://2130706433/","http://user:pass@example.org/","https://example.org/%0d%0aLocation:x","https://example.org\\@evil.org/")) {
            jdbc.update("UPDATE competition_links SET url=? WHERE id=?",url,Long.parseLong(id)); failure(link(id),409,"LINK_TARGET_BLOCKED");
        }
        verifyNoInteractions(dns);
    }
    @Test void storedTargetHostMismatchFailsClosedAndDoesNotResolveAnUntrustedHost() throws Exception {
        var row=publish(tag()); String id=linkId(row,"ANNOUNCEMENT");
        jdbc.update("UPDATE competition_links SET target_host='evil.example.org' WHERE id=?",Long.parseLong(id));
        failure(link(id),409,"LINK_TARGET_BLOCKED"); verifyNoInteractions(dns);
    }
    @Test void asciiIdnIsDisplayedTogetherWithTheReadableUnicodeHost() throws Exception {
        var row=publish(tag(),value -> value.put("announcementUrl","https://xn--fsqu00a.xn--0zwm56d/outbound-test"));
        var target=ok(link(linkId(row,"ANNOUNCEMENT"))); assertEquals("xn--fsqu00a.xn--0zwm56d",target.get("asciiHost").asText());
        assertEquals("例子.测试",target.get("unicodeHost").asText());
        var summary=summary(row,"ANNOUNCEMENT"); assertEquals(target.get("asciiHost"),summary.get("asciiHost")); assertEquals(target.get("unicodeHost"),summary.get("unicodeHost"));
    }
    @Test void httpSourceIsReturnedAsHttpWithoutPretendingItWasUpgradedOrCertified() throws Exception {
        var row=publish(tag(),value -> value.put("announcementUrl","http://example.org/unsecured-test"));
        var target=ok(link(linkId(row,"ANNOUNCEMENT"))); assertEquals("http://example.org/unsecured-test",target.get("url").asText());
        for (String flag:List.of("officiallyCertified","httpsVerified","registrationSucceeded","isOfficialPartner")) assertFalse(target.has(flag));
    }
    @Test void registrationPageCanBeReadWithoutAnyTeamAndCarriesAccurateTimeWarnings() throws Exception {
        for (String status:List.of("UNKNOWN","NOT_OPEN","CLOSED")) {
            var row=publish(tag(),value -> {
                value.put("entryMode","INDIVIDUAL");value.put("minMembers",1);value.put("maxMembers",1);
                if (status.equals("UNKNOWN")) value.put("registrationClosesAt",null);
                else if (status.equals("NOT_OPEN")) {value.put("registrationOpensAt",NOW.plusSeconds(60).toString());value.put("registrationClosesAt",NOW.plusSeconds(120).toString());}
                else {value.put("registrationOpensAt",NOW.minusSeconds(120).toString());value.put("registrationClosesAt",NOW.minusSeconds(60).toString());}
            });
            var target=ok(link(linkId(row,"REGISTRATION"))); assertEquals(status,target.get("registrationStatus").asText());
            assertFalse(target.has("teamId")); assertFalse(target.has("registeredCount"));
        }
    }
    @Test void cacheHeadersPreventTreatingAnOldPermissionCheckAsAPermanentRedirect() throws Exception {
        var row=publish(tag()); var response=link(linkId(row,"ANNOUNCEMENT")); assertEquals(200,response.statusCode());
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertEquals("nosniff",response.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertTrue(response.headers().firstValue("Location").isEmpty());
    }
    @Test void suspensionCommittedWhileDnsIsPendingIsSeenBeforeReturningTheTarget() throws Exception {
        var row=publish(tag()); String link=linkId(row,"ANNOUNCEMENT"); var draft=action(row,"revisions");
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var worker=Executors.newSingleThreadExecutor();
        when(dns.resolve(anyString())).thenAnswer(invocation -> {
            entered.countDown(); if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Test DNS gate not released");
            return new InetAddress[]{InetAddress.getByName("8.8.8.8")};
        });
        try {
            var pending=worker.submit(() -> link(link)); assertTrue(entered.await(10,TimeUnit.SECONDS));
            action(draft,"submit"); assertEquals("SUSPENDED",jdbc.queryForObject("SELECT publication_status FROM competition_scopes WHERE id=?",String.class,Long.parseLong(id(row))));
            release.countDown(); failure(pending.get(15,TimeUnit.SECONDS),404,"LINK_UNAVAILABLE");
        } finally { release.countDown();worker.shutdownNow(); }
    }
    @Test void linkContentDriftingDuringDnsIsNotSilentlySubstitutedIntoTheConfirmation() throws Exception {
        var row=publish(tag()); String link=linkId(row,"ANNOUNCEMENT");
        when(dns.resolve(anyString())).thenAnswer(invocation -> {
            jdbc.update("UPDATE competition_links SET url='https://example.org/changed-after-check' WHERE id=?",Long.parseLong(link));
            return new InetAddress[]{InetAddress.getByName("8.8.8.8")};
        });
        failure(link(link),409,"LINK_CHANGED");
    }
    @Test void writeMethodsCannotConvertTheReadEndpointIntoAUserSuppliedRedirect() throws Exception {
        var row=publish(tag()); String path="/competition-links/"+linkId(row,"ANNOUNCEMENT"); var before=state(row);
        for (String method:List.of("POST","PUT","DELETE")) {
            var response=owner.send(method,path,Map.of("url","https://evil.example.org/"),true);
            assertEquals(405,response.statusCode(),response.body()); assertTrue(response.headers().firstValue("Location").isEmpty());
        }
        assertEquals(before,state(row)); verifyNoInteractions(dns);
    }
}
