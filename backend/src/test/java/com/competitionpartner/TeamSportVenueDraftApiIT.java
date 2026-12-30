package com.competitionpartner;

import java.net.*;
import java.net.http.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.util.AopTestUtils;
import com.competitionpartner.modules.notification.service.NotificationService;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Synthetic records on a fresh real MySQL; no human venue/competition verification. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class TeamSportVenueDraftApiIT {
    final List<Long> cityIds=new ArrayList<>();
    String path(long team){return "/me/teams/"+team+"/sport-venue-draft";}
    long city(){long id=insert("INSERT INTO matching_cities(region_name,city_name,enabled,version,created_at,updated_at) VALUES('合成地区',?,TRUE,1,?,?)","场地测试-"+key(),Timestamp.from(NOW),Timestamp.from(NOW));cityIds.add(id);return id;}
    long venue(long city){return insert("INSERT INTO matching_sport_venues(city_id,code,name,enabled,version,created_at,updated_at) VALUES(?,?,'合成场地',TRUE,1,?,?)",city,"V_"+key().replace("-",""),Timestamp.from(NOW),Timestamp.from(NOW));}
    Map<String,Object> choice(long version,Long city,Long... venues){var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",version);b.put("mode",city==null?"UNKNOWN":"SELECTED");b.put("cityId",city==null?null:city.toString());b.put("venueIds",Arrays.stream(venues).map(Object::toString).toList());return b;}
    JsonNode draft(Client c,long team)throws Exception{return data(c.send("GET",path(team),null,false,null));}
    JsonNode rule(Client c,long team)throws Exception{return draft(c,team).get("sportVenueRequirement");}
    void save(Client c,long team,long version,Long city,Long... venues)throws Exception{data(c.send("PUT",path(team),choice(version,city,venues),true,key()));}

    @Test void defaultReadsDoNotCreateOrInferPrivateData()throws Exception{
        var c=account();long t=prepared(c);assertEquals("UNKNOWN",rule(c,t).get("mode").asText());
        assertTrue(rule(c,t).get("city").isNull());assertTrue(rule(c,t).get("venues").isEmpty());
        assertEquals(0,count("team_sport_venue_drafts",t));assertEquals(2,draft(c,t).get("teamVersion").asLong());
        long sub=submitAt(c,t,2).get("id").asLong();assertEquals("UNKNOWN",snapshot(c,t,sub).at("/sportVenueRequirement/mode").asText());
    }
    @Test void canonicalFiveChoicesFreezeCityAndVenueNames()throws Exception{
        var c=account();long t=prepared(c),city=city();Long[] ids=new Long[5];for(int i=0;i<5;i++)ids[i]=venue(city);
        save(c,t,2,city,ids[4],ids[3],ids[2],ids[1],ids[0]);assertEquals(5,rule(c,t).get("venues").size());assertEquals(ids[0].toString(),rule(c,t).at("/venues/0/id").asText());
        long sub=submitAt(c,t,3).get("id").asLong();var frozen=snapshot(c,t,sub).get("sportVenueRequirement");
        db.update("UPDATE matching_cities SET city_name='改名城市' WHERE id=?",city);db.update("UPDATE matching_sport_venues SET name='改名场地' WHERE city_id=?",city);
        assertEquals(frozen,snapshot(c,t,sub).get("sportVenueRequirement"));assertEquals("改名场地",rule(c,t).at("/venues/0/name").asText());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_venue_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void changingCityRequiresExplicitSameCityChoicesAndPreservesOldOnFailure()throws Exception{
        var c=account();long t=prepared(c),a=city(),b=city(),v=venue(a),w=venue(b);save(c,t,2,a,v);
        assertEquals(409,c.send("PUT",path(t),choice(3,b,v),true,key()).statusCode());assertEquals(Long.toString(a),rule(c,t).at("/city/id").asText());
        save(c,t,3,b,w);assertEquals(Long.toString(b),rule(c,t).at("/city/id").asText());assertEquals(Long.toString(w),rule(c,t).at("/venues/0/id").asText());
    }
    @Test void permissionsSessionCsrfAndNoAdminOverride()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);var other=account("ADMIN");var member=account();member(member,t);
        for(var actor:List.of(other,member)){assertEquals(404,actor.send("GET",path(t),null,false,null).statusCode());assertEquals(404,actor.send("PUT",path(t),choice(2,city,v),true,key()).statusCode());}
        assertEquals(401,new Client().send("GET",path(t),null,false,null).statusCode());assertEquals(403,c.send("PUT",path(t),choice(2,city,v),false,key()).statusCode());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.send("GET",path(t),null,false,null).statusCode());
    }
    @Test void malformedTypesUnknownFieldsQueriesAndKeysRejected()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);
        assertEquals(400,c.send("GET",path(t)+"?userId="+c.user,null,false,null).statusCode());
        assertEquals(400,c.send("PUT",path(t),choice(2,city,v),true,null).statusCode());
        for(var entry:Map.<String,Object>of("expectedVersion","2","cityId",city,"mode",1,"venueIds",List.of(v),"operatorId",c.user).entrySet()){
            var b=choice(2,city,v);b.put(entry.getKey(),entry.getValue());assertEquals(400,c.send("PUT",path(t),b,true,key()).statusCode(),entry.getKey());
        }
        assertEquals(400,c.send("GET",path(t).replace(Long.toString(t),"01"),null,false,null).statusCode());
        assertEquals(2,draft(c,t).get("teamVersion").asLong());
    }
    @Test void invalidCardinalityDuplicateAndIdsRejectedWithoutWrites()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);
        for(var values:List.of(List.of(),List.of(Long.toString(v),Long.toString(v)),List.of("0"),List.of("9223372036854775808"),List.of("1","2","3","4","5","6"))){
            var b=choice(2,city,v);b.put("venueIds",values);assertEquals(400,c.send("PUT",path(t),b,true,key()).statusCode());
        }
        var b=choice(2,null);b.put("cityId",Long.toString(city));assertEquals(400,c.send("PUT",path(t),b,true,key()).statusCode());
        assertEquals(0,count("team_sport_venue_drafts",t));
    }
    @Test void nonSportsCannotSaveOrSubmitDeclaredVenue()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);db.update("UPDATE competition_revisions SET category_code='TECHNOLOGY' WHERE id=?",revision);
        assertEquals(400,c.send("PUT",path(t),choice(2,city,v),true,key()).statusCode());
        db.update("UPDATE competition_revisions SET category_code='SPORTS' WHERE id=?",revision);save(c,t,2,city,v);
        db.update("UPDATE competition_revisions SET category_code='TECHNOLOGY' WHERE id=?",revision);assertEquals(400,c.send("POST",submissions(t),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode());
        save(c,t,3,null);assertEquals("UNKNOWN",rule(c,t).get("mode").asText());
    }
    @Test void disabledVenueBlocksSaveAndSubmitButCanBeCleared()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);save(c,t,2,city,v);db.update("UPDATE matching_sport_venues SET enabled=FALSE WHERE id=?",v);
        assertFalse(rule(c,t).at("/venues/0/enabled").asBoolean());assertEquals(409,c.send("PUT",path(t),choice(3,city,v),true,key()).statusCode());
        assertEquals(409,c.send("POST",submissions(t),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode());assertEquals(0,count("team_recruitment_submissions",t));
        save(c,t,3,null);assertEquals("UNKNOWN",rule(c,t).get("mode").asText());
    }
    @Test void disabledCityRetainsChoiceAndBlocksSubmit()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);save(c,t,2,city,v);db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",city);
        assertFalse(rule(c,t).at("/city/enabled").asBoolean());assertEquals(1,rule(c,t).get("venues").size());
        assertEquals(409,c.send("POST",submissions(t),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode());save(c,t,3,null);
    }
    @Test void disabledFrozenVenuePreventsApprovalAndUnclaimedAccess()throws Exception{approvalBlocked(false);}
    @Test void disabledFrozenCityPreventsApproval()throws Exception{approvalBlocked(true);}
    void approvalBlocked(boolean parent)throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);save(c,t,2,city,v);long sub=submitAt(c,t,3).get("id").asLong();var r=account("MODERATOR");
        assertEquals(404,r.send("GET","/admin/team-recruitment-submissions/"+sub,null,false,null).statusCode());
        data(r.send("POST","/admin/team-recruitment-submissions/"+sub+"/claim",Map.of("expectedVersion",1),true,key()));
        db.update(parent?"UPDATE matching_cities SET enabled=FALSE WHERE id=?":"UPDATE matching_sport_venues SET enabled=FALSE WHERE id=?",parent?city:v);
        var check=data(r.send("GET","/admin/team-recruitment-submissions/"+sub+"/readiness",null,false,null));assertTrue(check.get("issues").toString().contains("SPORT_VENUE_UNAVAILABLE"));
        assertEquals(409,approveClaimed(r,sub).statusCode());assertEquals("PENDING",snapshot(c,t,sub).get("state").asText());
        assertTrue(snapshot(c,t,sub).at("/sportVenueRequirement/city/enabled").asBoolean());
    }
    HttpResponse<String> approveClaimed(Client r,long sub)throws Exception{return r.send("POST","/admin/team-recruitment-submissions/"+sub+"/approve",Map.of("expectedVersion",2,"reason","合成审核非人工核验","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key());}
    @Test void approvedSnapshotNotPausedOrPublishedWithPrivateDetailsOnDisable()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);save(c,t,2,city,v);long sub=submitAt(c,t,3).get("id").asLong();approve(account("MODERATOR"),sub);
        db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",city);assertEquals("APPROVED",snapshot(c,t,sub).get("state").asText());assertEquals(sub,db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,t));
        var publicView=data(new Client().send("GET","/teams/"+t,null,false,null));assertNull(publicView.get("sportVenueRequirement"));assertFalse(publicView.toString().contains("合成场地"));
    }
    @Test void replayAfterClearRestoresReceiptOnlyAndCanonicalOrderMatches()throws Exception{
        var c=account();long t=prepared(c),city=city(),a=venue(city),b=venue(city);String k=key();var first=data(c.send("PUT",path(t),choice(2,city,b,a),true,k));
        save(c,t,3,null);assertEquals(first,data(c.send("PUT",path(t),choice(2,city,a,b),true,k)));assertEquals("UNKNOWN",rule(c,t).get("mode").asText());assertEquals(4,draft(c,t).get("teamVersion").asLong());
        assertEquals(409,c.send("PUT",path(t),choice(2,city,a),true,k).statusCode());assertEquals(409,c.send("PUT",path(t),choice(2,city,a),true,key()).statusCode());
    }
    @Test void pendingClosedExpiredAndChangedSourceRejectWrites()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);long sub=submitAt(c,t,2).get("id").asLong();assertEquals(409,c.send("PUT",path(t),choice(3,city,v),true,key()).statusCode());
        data(c.send("POST",submissions(t)+"/"+sub+"/withdraw",Map.of("expectedVersion",3,"reason","合成撤回"),true,key()));
        db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);assertEquals(404,c.send("PUT",path(t),choice(4,city,v),true,key()).statusCode());
        assertEquals(4,draft(c,t).get("teamVersion").asLong());assertEquals(0,count("team_sport_venue_drafts",t));
        db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);db.update("UPDATE team_revisions SET recruitment_deadline=? WHERE team_id=?",Timestamp.from(NOW.minusSeconds(1)),t);assertEquals(409,c.send("PUT",path(t),choice(4,city,v),true,key()).statusCode());
        db.update("UPDATE teams SET lifecycle='DISSOLVED',ended_at=?,end_reason='合成结束' WHERE id=?",Timestamp.from(NOW),t);assertEquals(409,c.send("PUT",path(t),choice(4,city,v),true,key()).statusCode());
    }
    @Test void notificationFailureRollsBackChoicesVersionEventAndReceipt()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);var target=AopTestUtils.<NotificationService>getUltimateTargetObject(notifications);String k=key();
        doThrow(new IllegalStateException("synthetic save rollback")).doCallRealMethod().when(target).publishTeamDraft(c.user,scope,revision,t,3);
        assertEquals(500,c.send("PUT",path(t),choice(2,city,v),true,k).statusCode());assertEquals(2,draft(c,t).get("teamVersion").asLong());assertEquals(0,count("team_sport_venue_drafts",t));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM business_idempotency WHERE actor_user_id=? AND operation='TEAM_SPORT_VENUE_DRAFT_SAVE'",Integer.class,c.user));
        assertEquals(3,data(c.send("PUT",path(t),choice(2,city,v),true,k)).get("version").asLong());
    }
    @Test void failedSubmissionRollsBackSnapshotAndPause()throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);save(c,t,2,city,v);var target=AopTestUtils.<NotificationService>getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("synthetic submission rollback")).when(target).publishTeamSubmission(eq(c.user),eq(scope),eq(revision),eq(t),anyLong(),eq("PENDING"));
        assertEquals(500,c.send("POST",submissions(t),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode());assertEquals(0,count("team_submission_sport_venues",t));assertEquals(3,draft(c,t).get("teamVersion").asLong());assertEquals("DRAFT",draft(c,t).get("reviewStatus").asText());
    }
    @Test void differentKeyConcurrentSavesHaveOnlyOneWinner()throws Exception{race(false);}
    @Test void sameKeyConcurrentSavesShareOneReceipt()throws Exception{race(true);}
    void race(boolean same)throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);String k=key();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{Callable<HttpResponse<String>> job=()->{start.await();return c.send("PUT",path(t),choice(2,city,v),true,same?k:key());};var a=pool.submit(job);var b=pool.submit(job);start.countDown();var responses=List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));assertEquals(same?2:1,responses.stream().filter(r->r.statusCode()==200).count());if(same)assertEquals(data(responses.get(0)),data(responses.get(1)));else assertEquals(1,responses.stream().filter(r->r.statusCode()==409).count());}finally{pool.shutdownNow();}
        assertEquals(3,draft(c,t).get("teamVersion").asLong());assertEquals(1,count("team_sport_venue_choices",t));
    }
    @Test void cityDisableLockIsRespectedBySave()throws Exception{disableLock(true,false);}
    @Test void venueDisableLockIsRespectedBySubmission()throws Exception{disableLock(false,true);}
    void disableLock(boolean parent,boolean submit)throws Exception{
        var c=account();long t=prepared(c),city=city(),v=venue(city);if(submit)save(c,t,2,city,v);var pool=Executors.newSingleThreadExecutor();
        try(var con=Objects.requireNonNull(db.getDataSource()).getConnection()){con.setAutoCommit(false);try(var st=con.prepareStatement(parent?"UPDATE matching_cities SET enabled=FALSE WHERE id=?":"UPDATE matching_sport_venues SET enabled=FALSE WHERE id=?")){st.setLong(1,parent?city:v);st.executeUpdate();}
            var job=pool.submit(()->submit?c.send("POST",submissions(t),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode():c.send("PUT",path(t),choice(2,city,v),true,key()).statusCode());Thread.sleep(250);assertFalse(job.isDone());con.commit();assertEquals(409,job.get(30,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}assertEquals(submit?3:2,draft(c,t).get("teamVersion").asLong());
    }
    @Test void databaseRejectsCrossCityDuplicateAndSixthSlots()throws Exception{
        var c=account();long t=prepared(c),city=city(),other=city(),v=venue(city),foreign=venue(other);save(c,t,2,city,v);
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_sport_venue_choices VALUES(?,?,?,2)",t,city,foreign));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_sport_venue_choices VALUES(?,?,?,2)",t,city,v));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_sport_venue_choices VALUES(?,?,?,6)",t,city,venue(city)));
        assertEquals(1,count("team_sport_venue_choices",t));long sub=submitAt(c,t,3).get("id").asLong();
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_submission_sport_venue_choices VALUES(?,?,?,?,?,?)",sub,city,foreign,2,"FOREIGN","合成"));
    }
    String matching(long team){return "/me/teams/"+team+"/matching-draft";}
    String recruitment(long team){return "/me/teams/"+team+"/recruitment-draft";}
    String submissions(long team){return "/me/teams/"+team+"/recruitment-submissions";}
    Map<String,Object> recruitmentBody(){return new LinkedHashMap<>(Map.of("expectedVersion",1,"content",body(),"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(Map.of("code","DEV","title","开发","targetCount",3,"skills",List.of()))));}
    long prepared(Client c)throws Exception{long team=create(c);data(c.send("PUT",recruitment(team),recruitmentBody(),true,key()));return team;}
    Map<String,Object> matchingBody(long version,List<String> goals,List<String> preferences){return Map.of("expectedVersion",version,"goals",goals,"cooperationPreferences",preferences);}
    JsonNode tags(Client c,long team)throws Exception{return data(c.send("GET",matching(team),null,false,null)).get("matching");}
    JsonNode submitAt(Client c,long team,long version)throws Exception{return data(c.send("POST",submissions(team),Map.of("expectedVersion",version,"eligibilityAcknowledged",true),true,key()));}
    JsonNode snapshot(Client c,long team,long id)throws Exception{return data(c.send("GET",submissions(team)+"/"+id,null,false,null));}
    int count(String table,long team){return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE team_id=?",Integer.class,team);}
    long member(Client user,long team){long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,team);long member=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at,position_id) VALUES(?,?,?,'MEMBER',?,?)",team,scope,user.user,Timestamp.from(NOW),position);db.update("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) VALUES(?,?,?,?)",scope,user.user,team,member);return member;}
    JsonNode approve(Client reviewer,long id)throws Exception{data(reviewer.send("POST","/admin/team-recruitment-submissions/"+id+"/claim",Map.of("expectedVersion",1),true,key()));return data(reviewer.send("POST","/admin/team-recruitment-submissions/"+id+"/approve",Map.of("expectedVersion",2,"reason","自动化独立审核夹具，非人工核验","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),true,key()));}
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @MockitoBean Clock clock;
    @MockitoSpyBean NotificationService notifications;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    long series,event,scope,revision;
    static final Instant NOW=Instant.parse("2026-11-11T10:00:00Z");
    static final String PASSWORD="Team-test-isolated-passphrase-42";
    class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        String csrf;long user;
        HttpResponse<String> send(String method,String path,Object body,boolean token,String key) throws Exception {
            var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(20));
            if(token && csrf!=null)req.header("X-CSRF-TOKEN",csrf);if(key!=null)req.header("Idempotency-Key",key);
            if(body!=null)req.header("Content-Type","application/json");
            return http.send(req.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        void token() throws Exception {csrf=data(send("GET","/auth/csrf",null,false,null)).get("token").asText();}
    }
    JsonNode data(HttpResponse<String> response){assertTrue(response.statusCode()==200 || response.statusCode()==201,response.body());return json.readTree(response.body()).get("data");}
    String key(){return UUID.randomUUID().toString();}
    Client account(String... roles) throws Exception {
        var c=new Client();c.token();String email="matching-tags-"+key()+"@example.invalid";
        c.user=Long.parseLong(data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化匹配条件测试","ageBand","ADULT"),true,null)).get("id").asText());users.add(c.user);
        for(String role:roles)db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);
        data(c.send("POST","/auth/login",Map.of("email",email,"password",PASSWORD),true,null));c.token();return c;
    }
    long insert(String sql,Object... args){var holder=new GeneratedKeyHolder();db.update(c->{var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);return p;},holder);return holder.getKey().longValue();}
    @BeforeEach void fixture() throws Exception {
        assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));
        assertTrue(db.queryForObject("SELECT VERSION()",String.class).startsWith("8."));
        when(clock.instant()).thenReturn(NOW);when(clock.millis()).thenReturn(NOW.toEpochMilli());when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        var owner=account();
        series=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,?,'自动化夹具，非主办方')",owner.user,"团队测试-"+key());
        event=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'test','非真实届次')",series,owner.user);
        scope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,owner.user);
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化团队赛事（非真实）','SPORTS','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,owner.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);
    }
    @AfterEach void cleanup(){
        if(scope!=0){db.update("UPDATE teams SET approved_submission_id=NULL,recruitment_edit_base_id=NULL WHERE scope_id=?",scope);String teams="SELECT id FROM teams WHERE scope_id="+scope;
            db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions s ON s.id=e.submission_id WHERE s.scope_id=?",scope);
            db.update("DELETE FROM team_position_events WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM notifications WHERE scope_id=?",scope);db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);
            db.update("DELETE FROM team_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);
            db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.team_id IN ("+teams+")");db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_recruitment_submissions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_draft_events WHERE team_id IN ("+teams+")");db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+teams+")");db.update("DELETE FROM team_positions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_revisions WHERE team_id IN ("+teams+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
            db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);db.update("DELETE FROM competition_scopes WHERE id=?",scope);db.update("DELETE FROM competition_events WHERE id=?",event);db.update("DELETE FROM competition_series WHERE id=?",series);
        }
        for(long city:cityIds){db.update("DELETE FROM matching_sport_venues WHERE city_id=?",city);db.update("DELETE FROM matching_cities WHERE id=?",city);}
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}

}
