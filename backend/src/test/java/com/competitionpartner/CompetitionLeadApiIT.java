package com.competitionpartner;

import java.net.*;
import java.net.http.*;
import java.sql.Connection;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP/MySQL, isolated accounts; source URLs are never fetched. Published target is an explicit SQL fixture. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.competition-leads.submissions-per-minute=1000"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CompetitionLeadApiIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    Actor owner,other,reviewer,reviewer2;
    long scope;
    static final String PASSWORD="Lead-isolated-test-passphrase-42";
    static final String REVIEW="/admin/competition-leads/";
    final class Actor {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).connectTimeout(Duration.ofSeconds(5)).build();
        long id; String csrf;
        HttpResponse<String> request(String method,String path,Object body,String key,boolean token) throws Exception {
            var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(30));
            if(token && csrf!=null) b.header("X-CSRF-TOKEN",csrf);
            if(key!=null) b.header("Idempotency-Key",key);
            if(body!=null) b.header("Content-Type","application/json");
            b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            return http.send(b.build(),HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> get(String path) throws Exception { return request("GET",path,null,null,false); }
        HttpResponse<String> post(String path,Object body,String key) throws Exception { return request("POST",path,body,key,true); }
        void csrf() throws Exception { csrf=data(get("/auth/csrf")).get("token").asText(); }
    }
    static String key() { return UUID.randomUUID().toString(); }
    JsonNode data(HttpResponse<String> r) throws Exception { assertTrue(r.statusCode()<300,r.body());return json.readTree(r.body()).get("data"); }
    Actor actor(boolean review) throws Exception {
        var a=new Actor();a.csrf();String email="lead-it-"+key()+"@example.invalid";
        a.id=data(a.post("/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","线索自动化测试（非真实用户）","ageBand","ADULT"),null)).get("id").asLong();users.add(a.id);
        if(review) jdbc.update("INSERT INTO user_roles(user_id,role) VALUES(?,'MODERATOR')",a.id);
        a.csrf();data(a.post("/auth/login",Map.of("email",email,"password",PASSWORD),null));a.csrf();return a;
    }
    @BeforeAll void prepare() throws Exception {
        assertEquals("competition_partner_test",jdbc.queryForObject("SELECT DATABASE()",String.class));
        try(Connection c=dataSource.getConnection()) { assertEquals("MySQL",c.getMetaData().getDatabaseProductName()); }
        owner=actor(false);other=actor(false);reviewer=actor(true);reviewer2=actor(true);
        // Explicit fixture for association rules, not a claim that an operator verified a real competition.
        jdbc.update("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,?,'线索测试机构（非真实）')",owner.id,key());
        long series=jdbc.queryForObject("SELECT MAX(id) FROM competition_series WHERE owner_user_id=?",Long.class,owner.id);
        jdbc.update("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'2026','测试届次')",series,owner.id);
        long event=jdbc.queryForObject("SELECT MAX(id) FROM competition_events WHERE owner_user_id=?",Long.class,owner.id);
        jdbc.update("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code) VALUES(?,?,'MAIN')",event,owner.id);
        scope=jdbc.queryForObject("SELECT MAX(id) FROM competition_scopes WHERE owner_user_id=?",Long.class,owner.id);
        jdbc.update("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,location_mode,time_zone,review_status) VALUES(?,?,'非真实赛事SQL夹具','TECHNOLOGY','UNKNOWN','UNKNOWN','Asia/Shanghai','APPROVED')",scope,owner.id);
        long revision=jdbc.queryForObject("SELECT id FROM competition_revisions WHERE scope_id=?",Long.class,scope);
        jdbc.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=?,publication_status='PUBLISHED' WHERE id=?",revision,revision,scope);
    }
    @BeforeEach void restoreScope() { jdbc.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope); }
    @AfterAll void cleanup() {
        if(users.isEmpty()) return;
        String marks=String.join(",",Collections.nCopies(users.size(),"?")); Object[] ids=users.toArray();
        String leads="SELECT id FROM competition_leads WHERE submitter_id IN ("+marks+")";
        jdbc.update("DELETE FROM notifications WHERE lead_id IN ("+leads+")",ids);
        jdbc.update("DELETE FROM competition_lead_events WHERE lead_id IN ("+leads+")",ids);
        jdbc.update("DELETE FROM competition_leads WHERE submitter_id IN ("+marks+")",ids);
        jdbc.update("DELETE FROM business_idempotency WHERE actor_user_id IN ("+marks+")",ids);
        if(scope>0) { jdbc.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);jdbc.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);jdbc.update("DELETE FROM competition_scopes WHERE id=?",scope); }
        jdbc.update("DELETE FROM competition_events WHERE owner_user_id IN ("+marks+")",ids);
        jdbc.update("DELETE FROM competition_series WHERE owner_user_id IN ("+marks+")",ids);
        jdbc.update("DELETE FROM user_roles WHERE user_id IN ("+marks+")",ids);
        jdbc.update("DELETE FROM user_profiles WHERE user_id IN ("+marks+")",ids);
        jdbc.update("DELETE FROM users WHERE id IN ("+marks+")",ids);
    }
    Map<String,Object> body(String marker) { return Map.of("sourceUrl","https://example.com/lead/"+marker,"note","自动化线索（非真实赛事） "+marker); }
    long create() throws Exception { return data(owner.post("/competition-leads",body(key()),key())).get("id").asLong(); }
    void claim(long id) throws Exception { data(reviewer.post(REVIEW+id+"/claim",Map.of("expectedVersion",1),key())); }
    Map<String,Object> decision(String outcome,Long target,long version) { var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",version);b.put("outcome",outcome);b.put("resolvedScopeId",target);b.put("resolutionNote","测试处理说明，不是真实核验");return b; }
    long count(String table,long id) { return jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE lead_id=?",Long.class,id); }
    @Test void privateCreationAndMinimalQueue() throws Exception {
        long id=create();var own=data(owner.get("/me/competition-leads/"+id));assertEquals("SUBMITTED",own.get("status").asText());
        assertFalse(own.has("submitterId"));assertFalse(own.has("assigneeId"));assertEquals(1,own.get("events").size());
        var list=data(reviewer.get("/admin/competition-leads"));assertTrue(list.get("items").size()>0);
        assertFalse(list.toString().contains("sourceUrl"));assertFalse(list.toString().contains("note"));
        assertEquals(404,reviewer.get(REVIEW+id).statusCode());
    }
    @Test void authenticationCsrfAndObjectAuthorization() throws Exception {
        long id=create();var anonymous=new Actor();
        assertEquals(401,anonymous.get("/me/competition-leads/"+id).statusCode());
        assertEquals(403,anonymous.post("/competition-leads",body(key()),key()).statusCode());
        assertEquals(404,other.get("/me/competition-leads/"+id).statusCode());
        assertEquals(404,reviewer.get("/me/competition-leads/"+id).statusCode());
        assertEquals(403,owner.get("/admin/competition-leads").statusCode());
        assertEquals(403,owner.request("POST","/competition-leads",body(key()),key(),false).statusCode());
    }
    @Test void cannotSpoofActorOrState() throws Exception {
        var b=new LinkedHashMap<>(body(key()));b.put("submitterId",other.id);b.put("status","RESOLVED");
        assertEquals(400,owner.post("/competition-leads",b,key()).statusCode());
    }
    @Test void refusesDangerousSourceUrlsWithoutFetching() throws Exception {
        for(String url:List.of("javascript:alert(1)","http://127.0.0.1/a","http://localhost/a","https://user:pass@example.com/a","https://example.com:8000/a","http://0x7f000001/a","https://example.com/%0a"))
            assertEquals(400,owner.post("/competition-leads",Map.of("sourceUrl",url,"note","测试"),key()).statusCode());
    }
    @Test void validatesNotesKeysPagesAndIds() throws Exception {
        assertEquals(400,owner.post("/competition-leads",Map.of("sourceUrl","https://example.com/a","note"," "),key()).statusCode());
        assertEquals(400,owner.post("/competition-leads",Map.of("sourceUrl","https://example.com/a","note","x".repeat(1001)),key()).statusCode());
        assertEquals(400,owner.post("/competition-leads",body(key()),null).statusCode());
        assertEquals(400,owner.get("/me/competition-leads?page=0").statusCode());
        assertEquals(400,reviewer.get("/admin/competition-leads?size=51").statusCode());
        assertEquals(400,owner.get("/me/competition-leads/9223372036854775808").statusCode());
    }
    @Test void createReplayAndMismatchedPayload() throws Exception {
        String k=key();var b=body(key());var first=owner.post("/competition-leads",b,k);var second=owner.post("/competition-leads",b,k);
        assertEquals(201,first.statusCode());assertEquals(data(first),data(second));
        long id=data(first).get("id").asLong();assertEquals(1,count("competition_lead_events",id));
        assertEquals(409,owner.post("/competition-leads",body(key()),k).statusCode());
    }
    @Test void concurrentCreateKeyMakesOneLead() throws Exception {
        String k=key();var b=body(key());
        var pool=Executors.newFixedThreadPool(4);try {
            var start=new CountDownLatch(1);var jobs=new ArrayList<Future<HttpResponse<String>>>();
            for(int i=0;i<4;i++) jobs.add(pool.submit(() -> {start.await();return owner.post("/competition-leads",b,k);}));
            start.countDown();Set<String> ids=new HashSet<>();for(var job:jobs) ids.add(data(job.get(20,TimeUnit.SECONDS)).get("id").asText());assertEquals(1,ids.size());
        } finally { pool.shutdownNow(); }
    }
    @Test void concurrentClaimOnlyOneReviewerWins() throws Exception {
        long id=create();var pool=Executors.newFixedThreadPool(2);try {
            var start=new CountDownLatch(1);var a=pool.submit(() -> {start.await();return reviewer.post(REVIEW+id+"/claim",Map.of("expectedVersion",1),key());});
            var b=pool.submit(() -> {start.await();return reviewer2.post(REVIEW+id+"/claim",Map.of("expectedVersion",1),key());});start.countDown();
            var statuses=List.of(a.get(20,TimeUnit.SECONDS).statusCode(),b.get(20,TimeUnit.SECONDS).statusCode());assertEquals(1,Collections.frequency(statuses,200));assertEquals(1,Collections.frequency(statuses,404));
            assertEquals(2,count("competition_lead_events",id));
        } finally { pool.shutdownNow(); }
    }
    @Test void ownLeadHiddenFromReviewerQueueAndCannotSelfClaim() throws Exception {
        long id=data(reviewer.post("/competition-leads",body(key()),key())).get("id").asLong();
        assertEquals(404,reviewer.post(REVIEW+id+"/claim",Map.of("expectedVersion",1),key()).statusCode());
        for(var item:data(reviewer.get("/admin/competition-leads")).get("items")) assertNotEquals(Long.toString(id),item.get("id").asText());
    }
    @Test void versionConflictAndRequiredAssignment() throws Exception {
        long id=create();assertEquals(404,reviewer.post(REVIEW+id+"/decide",decision("REJECTED",null,1),key()).statusCode());
        assertEquals(409,reviewer.post(REVIEW+id+"/claim",Map.of("expectedVersion",99),key()).statusCode());claim(id);
        assertEquals(404,reviewer2.get(REVIEW+id).statusCode());
        assertEquals(404,reviewer2.post(REVIEW+id+"/decide",decision("REJECTED",null,2),key()).statusCode());
        assertEquals(409,reviewer.post(REVIEW+id+"/decide",decision("REJECTED",null,1),key()).statusCode());assertEquals(2,count("competition_lead_events",id));
    }
    @Test void rejectedResultNotificationAndIdempotency() throws Exception {
        long id=create();String claimKey=key();var claimBody=Map.of("expectedVersion",1);
        assertEquals(data(reviewer.post(REVIEW+id+"/claim",claimBody,claimKey)),data(reviewer.post(REVIEW+id+"/claim",claimBody,claimKey)));
        String k=key();var b=decision("REJECTED",null,2);var first=data(reviewer.post(REVIEW+id+"/decide",b,k));
        assertEquals(first,data(reviewer.post(REVIEW+id+"/decide",b,k)));assertEquals("REJECTED",first.get("status").asText());
        assertEquals(1,count("notifications",id));assertEquals(3,count("competition_lead_events",id));
        assertEquals("/account/competition-leads/"+id,jdbc.queryForObject("SELECT target_path FROM notifications WHERE lead_id=?",String.class,id));
        assertEquals(409,reviewer.post(REVIEW+id+"/decide",b,key()).statusCode());
        assertEquals(409,reviewer.post(REVIEW+id+"/decide",decision("RESOLVED",scope,2),k).statusCode());
        assertEquals("测试处理说明，不是真实核验",data(owner.get("/me/competition-leads/"+id)).get("resolutionNote").asText());
    }
    @Test void associationRequiresPublishedTargetAndHidesLaterSuspension() throws Exception {
        long id=create();claim(id);
        assertEquals(400,reviewer.post(REVIEW+id+"/decide",decision("RESOLVED",null,2),key()).statusCode());
        assertEquals(400,reviewer.post(REVIEW+id+"/decide",decision("REJECTED",scope,2),key()).statusCode());
        assertEquals(409,reviewer.post(REVIEW+id+"/decide",decision("RESOLVED",Long.MAX_VALUE,2),key()).statusCode());
        jdbc.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);
        assertEquals(409,reviewer.post(REVIEW+id+"/decide",decision("RESOLVED",scope,2),key()).statusCode());
        restoreScope();data(reviewer.post(REVIEW+id+"/decide",decision("RESOLVED",scope,2),key()));
        assertTrue(data(owner.get("/me/competition-leads/"+id)).get("resolvedAvailable").asBoolean());
        jdbc.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);
        var hidden=data(owner.get("/me/competition-leads/"+id));assertFalse(hidden.get("resolvedAvailable").asBoolean());assertTrue(hidden.get("resolvedScopeId").isNull());
    }
    @Test void notificationFailureRollsBackDecisionEventsAndReceipt() throws Exception {
        long id=create();claim(id);String k=key();
        jdbc.update("INSERT INTO notifications(recipient_id,event_key,kind,lead_id,title,body,target_path) VALUES(?,?,'LEAD_RESULT',?,'测试故障注入','占用事件键','/account/competition-leads/1')",owner.id,"lead:"+id+":REJECTED",id);
        assertEquals(500,reviewer.post(REVIEW+id+"/decide",decision("REJECTED",null,2),k).statusCode());
        assertEquals("IN_REVIEW",jdbc.queryForObject("SELECT status FROM competition_leads WHERE id=?",String.class,id));assertEquals(2,count("competition_lead_events",id));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE operation='LEAD_DECIDE' AND target_id=?",Long.class,id));
        jdbc.update("DELETE FROM notifications WHERE lead_id=?",id);data(reviewer.post(REVIEW+id+"/decide",decision("REJECTED",null,2),k));
    }
    @Test void databaseRejectsInvalidStateAndSelfAssignment() throws Exception {
        long id=create();
        var state=assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE competition_leads SET status='RESOLVED' WHERE id=?",id));
        assertEquals(3819,((java.sql.SQLException)state.getMostSpecificCause()).getErrorCode());
        var self=assertThrows(DataAccessException.class,() -> jdbc.update("UPDATE competition_leads SET status='IN_REVIEW',assignee_id=submitter_id,claimed_at=CURRENT_TIMESTAMP(6) WHERE id=?",id));
        assertEquals(3819,((java.sql.SQLException)self.getMostSpecificCause()).getErrorCode());
    }
    @Test void concurrentDecisionReplayCreatesOneNotification() throws Exception {
        long id=create();claim(id);String k=key();var b=decision("REJECTED",null,2);
        var pool=Executors.newFixedThreadPool(2);try { var start=new CountDownLatch(1);var a=pool.submit(() -> {start.await();return reviewer.post(REVIEW+id+"/decide",b,k);});var c=pool.submit(() -> {start.await();return reviewer.post(REVIEW+id+"/decide",b,k);});start.countDown();assertEquals(data(a.get(20,TimeUnit.SECONDS)),data(c.get(20,TimeUnit.SECONDS))); } finally { pool.shutdownNow(); }
        assertEquals(1,count("notifications",id));assertEquals(3,count("competition_lead_events",id));
    }
    @Test void openApiPagesCannotAliasUnrelatedPrivateResponseModels() throws Exception {
        var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());var document=json.readTree(response.body());
        var lead=pageSchema(document,"/api/v1/me/competition-leads");
        assertFalse(lead.get("properties").has("unreadCount"));
        assertEquals("#/components/schemas/CompetitionLeadItem",lead.get("properties").get("items").get("items").get("$ref").asText());
        var notifications=pageSchema(document,"/api/v1/notifications");
        assertTrue(notifications.get("properties").has("unreadCount"));
        assertEquals("#/components/schemas/NotificationItem",notifications.get("properties").get("items").get("items").get("$ref").asText());
        var drafts=pageSchema(document,"/api/v1/me/competition-drafts");
        assertFalse(drafts.get("properties").has("unreadCount"));
        assertNotEquals(lead,drafts);
    }
    private JsonNode pageSchema(JsonNode document,String path) {
        var schema=document.get("paths").get(path).get("get").get("responses").get("200").get("content").properties().iterator().next().getValue().get("schema");
        var envelope=document.get("components").get("schemas").get(schema.get("$ref").asText().substring("#/components/schemas/".length()));
        var reference=envelope.get("properties").get("data").get("$ref").asText();
        return document.get("components").get("schemas").get(reference.substring("#/components/schemas/".length()));
    }
}
