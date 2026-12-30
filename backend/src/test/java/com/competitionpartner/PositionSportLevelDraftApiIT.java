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

/** Synthetic SQL fixtures do not verify real competitions or human approval. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class PositionSportLevelDraftApiIT {

    String positionPath(long team){return "/me/teams/"+team+"/positions/DEV/sport-level-draft";}
    long configured(Client c,long s)throws Exception{long t=prepared(c);data(c.send("PUT",path(t),sportBody(2,s),true,key()));return t;}
    long scale(long sport){
        long id=insert("INSERT INTO matching_sport_level_scales(sport_id,code,name,level_count,enabled,version,created_at,updated_at) VALUES(?,?,'合成量表（非标准）',20,TRUE,1,?,?)",sport,"S_"+key().replace("-",""),Timestamp.from(NOW),Timestamp.from(NOW));
        for(int i=0;i<20;i++)db.update("INSERT INTO matching_sport_scale_levels VALUES(?,?,?,?)",id,i,"L_"+i,"合成等级"+i);
        return id;
    }
    Map<String,Object> requirement(long version,String mode,boolean hard,Long scale,Integer lo,Integer hi,Integer target){
        var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",version);b.put("mode",mode);b.put("hardRequired",hard);b.put("scaleId",scale==null?null:scale.toString());b.put("minimumIndex",lo);b.put("maximumIndex",hi);b.put("targetIndex",target);return b;
    }
    Map<String,Object> range(long version,long scale){return requirement(version,"RANGE",true,scale,0,19,10);}
    Map<String,Object> simple(long version,String mode){return requirement(version,mode,false,null,null,null,null);}
    JsonNode positionDraft(Client c,long t)throws Exception{return data(c.send("GET",positionPath(t),null,false,null));}
    JsonNode rule(Client c,long t)throws Exception{return positionDraft(c,t).get("sportLevelRequirement");}
    @Test void modesEndpointsAndReplayDoNotRestoreOldContent()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s);assertEquals("UNKNOWN",rule(c,t).get("mode").asText());
        String k=key();var b=range(3,scale);var saved=data(c.send("PUT",positionPath(t),b,true,k));assertEquals(4,saved.get("version").asLong());
        var r=rule(c,t);assertEquals(0,r.at("/selection/minimum/index").asInt());assertEquals(19,r.at("/selection/maximum/index").asInt());assertEquals(10,r.at("/selection/target/index").asInt());
        assertEquals(saved,data(c.send("PUT",positionPath(t),b,true,k)));assertEquals(409,c.send("PUT",positionPath(t),simple(3,"ANY"),true,k).statusCode());
        data(c.send("PUT",positionPath(t),simple(4,"ANY"),true,key()));assertTrue(rule(c,t).get("selection").isNull());
        data(c.send("PUT",positionPath(t),simple(5,"UNKNOWN"),true,key()));assertEquals(saved,data(c.send("PUT",positionPath(t),b,true,k)));assertEquals("UNKNOWN",rule(c,t).get("mode").asText());
        assertEquals(6,positionDraft(c,t).get("teamVersion").asLong());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_memberships WHERE team_id=?",Integer.class,t));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_level_preferences WHERE user_id=?",Integer.class,c.user));
    }
    @Test void currentCaptainOnlyCsrfAndNoInputIdentity()throws Exception{
        var c=account();long s=sport(),t=configured(c,s);var member=account();member(member,t);var guest=new Client();guest.token();assertEquals(401,guest.send("GET",positionPath(t),null,false,null).statusCode());
        for(var other:List.of(member,account("ADMIN"),account("MODERATOR"),account())){assertEquals(404,other.send("GET",positionPath(t),null,false,null).statusCode());assertEquals(404,other.send("PUT",positionPath(t),simple(3,"ANY"),true,key()).statusCode());}
        assertEquals(403,c.send("PUT",positionPath(t),simple(3,"ANY"),false,key()).statusCode());assertEquals(400,c.send("GET",positionPath(t)+"?userId=1",null,false,null).statusCode());
        var b=simple(3,"ANY");b.put("actorId",c.user);assertEquals(400,c.send("PUT",positionPath(t),b,true,key()).statusCode());
        assertEquals(404,c.send("GET",positionPath(t).replace("/DEV/","/dev/"),null,false,null).statusCode());
    }
    @Test void strictTypesAndInvalidRangesHaveNoSideEffects()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s);
        for(var b:List.of(requirement(3,"RANGE",true,scale,4,3,null),requirement(3,"RANGE",false,scale,0,19,20),requirement(3,"RANGE",false,scale,-1,19,null),requirement(3,"RANGE",false,scale,0,20,null),requirement(3,"ANY",true,null,null,null,null),requirement(3,"UNKNOWN",false,scale,0,1,null),requirement(3,"RANGE",false,null,0,1,null))){assertEquals(400,c.send("PUT",positionPath(t),b,true,key()).statusCode());}
        for(var entry:Map.of("minimumIndex","0","maximumIndex",19.0,"hardRequired","true","scaleId",scale,"mode",1,"expectedVersion","3").entrySet()){
            var b=range(3,scale);b.put(entry.getKey(),entry.getValue());assertEquals(400,c.send("PUT",positionPath(t),b,true,key()).statusCode());
        }
        assertEquals(3,positionDraft(c,t).get("teamVersion").asLong());assertEquals("UNKNOWN",rule(c,t).get("mode").asText());
    }
    @Test void singleLevelRangeAndNoTargetAreValid()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s);data(c.send("PUT",positionPath(t),requirement(3,"RANGE",false,scale,0,0,null),true,key()));
        assertTrue(rule(c,t).at("/selection/target").isNull());assertFalse(rule(c,t).get("hardRequired").asBoolean());
    }
    @Test void domainProjectAndScaleMustBeExplicitAndEnabled()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s),wrong=scale(sport());
        assertEquals(409,c.send("PUT",positionPath(t),range(3,wrong),true,key()).statusCode());
        db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",scale);assertEquals(409,c.send("PUT",positionPath(t),range(3,scale),true,key()).statusCode());
        db.update("UPDATE competition_revisions SET category_code='TECHNOLOGY' WHERE id=?",revision);assertEquals(400,c.send("PUT",positionPath(t),simple(3,"ANY"),true,key()).statusCode());
    }
    @Test void projectChangeRequiresExplicitClearEvenForAny()throws Exception{
        var c=account();long s=sport(),other=sport(),t=configured(c,s);data(c.send("PUT",positionPath(t),simple(3,"ANY"),true,key()));
        for(Long id:Arrays.asList(null,other))assertEquals(409,c.send("PUT",path(t),sportBody(4,id),true,key()).statusCode());
        data(c.send("PUT",path(t),sportBody(4,s),true,key()));assertEquals("ANY",rule(c,t).get("mode").asText());
        data(c.send("PUT",positionPath(t),simple(5,"UNKNOWN"),true,key()));data(c.send("PUT",path(t),sportBody(6,other),true,key()));
    }
    @Test void disabledScaleDraftRemainsReadableAndClearableButNotSubmittable()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s);data(c.send("PUT",positionPath(t),range(3,scale),true,key()));db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",scale);
        assertFalse(rule(c,t).at("/selection/scaleEnabled").asBoolean());assertEquals(409,c.send("POST",submissions(t),Map.of("expectedVersion",4,"eligibilityAcknowledged",true),true,key()).statusCode());
        assertEquals(0,count("team_recruitment_submissions",t));data(c.send("PUT",positionPath(t),simple(4,"UNKNOWN"),true,key()));submitAt(c,t,5);
    }
    @Test void frozenDefinitionReviewRecheckAndNoAutomaticRebind()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s);data(c.send("PUT",positionPath(t),range(3,scale),true,key()));long sub=submitAt(c,t,4).get("id").asLong();
        assertEquals("合成量表（非标准）",snapshot(c,t,sub).at("/positions/0/sportLevelRequirement/selection/scaleName").asText());
        db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",scale);long newer=scale(s);
        var r=snapshot(c,t,sub).at("/positions/0/sportLevelRequirement");assertEquals(Long.toString(scale),r.at("/selection/scaleId").asText());assertTrue(r.at("/selection/scaleEnabled").asBoolean());
        var reviewer=account("MODERATOR");data(reviewer.send("POST","/admin/team-recruitment-submissions/"+sub+"/claim",Map.of("expectedVersion",1),true,key()));
        assertTrue(data(reviewer.send("GET","/admin/team-recruitment-submissions/"+sub+"/readiness",null,false,null)).get("issues").toString().contains("SPORT_LEVEL_UNAVAILABLE"));
        var approval=Map.of("expectedVersion",2,"reason","合成独立审核","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true));assertEquals(409,reviewer.send("POST","/admin/team-recruitment-submissions/"+sub+"/approve",approval,true,key()).statusCode());
        db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",newer);db.update("UPDATE matching_sport_level_scales SET enabled=TRUE WHERE id=?",scale);data(reviewer.send("POST","/admin/team-recruitment-submissions/"+sub+"/approve",approval,true,key()));
        db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",scale);assertEquals(sub,db.queryForObject("SELECT approved_submission_id FROM teams WHERE id=?",Long.class,t));
    }
    @Test void oldSnapshotUnknownAndPendingCannotChange()throws Exception{
        var c=account();long s=sport(),t=configured(c,s);long sub=submitAt(c,t,3).get("id").asLong();assertEquals("UNKNOWN",snapshot(c,t,sub).at("/positions/0/sportLevelRequirement/mode").asText());
        assertEquals(409,c.send("PUT",positionPath(t),simple(4,"ANY"),true,key()).statusCode());
    }
    @Test void notificationFailureRollsBackVersionRuleAndReceipt()throws Exception{
        var c=account();long s=sport(),t=configured(c,s);var target=AopTestUtils.<NotificationService>getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("synthetic rollback")).doCallRealMethod().when(target).publishTeamDraft(c.user,scope,revision,t,4);String k=key();
        assertEquals(500,c.send("PUT",positionPath(t),simple(3,"ANY"),true,k).statusCode());assertEquals("UNKNOWN",rule(c,t).get("mode").asText());assertEquals(3,positionDraft(c,t).get("teamVersion").asLong());assertEquals(4,data(c.send("PUT",positionPath(t),simple(3,"ANY"),true,k)).get("version").asLong());
    }
    @Test void submitFailureRollsBackFrozenLevelAndTeamVersion()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s);data(c.send("PUT",positionPath(t),range(3,scale),true,key()));var target=AopTestUtils.<NotificationService>getUltimateTargetObject(notifications);
        doThrow(new IllegalStateException("synthetic submit rollback")).when(target).publishTeamSubmission(eq(c.user),eq(scope),eq(revision),eq(t),anyLong(),eq("PENDING"));
        assertEquals(500,c.send("POST",submissions(t),Map.of("expectedVersion",4,"eligibilityAcknowledged",true),true,key()).statusCode());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_submission_position_sport_levels",Integer.class));assertEquals(4,positionDraft(c,t).get("teamVersion").asLong());
    }
    @Test void concurrentDifferentKeysOnlyOneVersionWins()throws Exception{race(false);}
    @Test void concurrentSameKeyReturnsOneReceipt()throws Exception{race(true);}
    void race(boolean same)throws Exception{
        var c=account();long s=sport(),t=configured(c,s);String k=key();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{Callable<HttpResponse<String>> job=()->{start.await();return c.send("PUT",positionPath(t),simple(3,"ANY"),true,same?k:key());};var a=pool.submit(job);var b=pool.submit(job);start.countDown();var responses=List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));
            assertEquals(same?2:1,responses.stream().filter(r->r.statusCode()==200).count());if(same)assertEquals(data(responses.get(0)),data(responses.get(1)));else assertEquals(1,responses.stream().filter(r->r.statusCode()==409).count());
        }finally{pool.shutdownNow();}assertEquals(4,positionDraft(c,t).get("teamVersion").asLong());
    }
    @Test void scaleDisableLockPreventsStaleSave()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s);var pool=Executors.newSingleThreadExecutor();
        try(var con=Objects.requireNonNull(db.getDataSource()).getConnection()){con.setAutoCommit(false);try(var st=con.prepareStatement("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?")){st.setLong(1,scale);st.executeUpdate();}
            var job=pool.submit(()->c.send("PUT",positionPath(t),range(3,scale),true,key()).statusCode());Thread.sleep(200);assertFalse(job.isDone());con.commit();assertEquals(409,job.get(30,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}assertEquals(3,positionDraft(c,t).get("teamVersion").asLong());
    }
    @Test void databaseRejectsImpossibleRangeMissingLevelAndCrossSport()throws Exception{
        var c=account();long s=sport(),scale=scale(s),other=scale(sport()),t=configured(c,s);data(c.send("PUT",positionPath(t),range(3,scale),true,key()));long position=positionDraft(c,t).get("positionId").asLong();
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_position_sport_level_rules SET scale_id=? WHERE position_id=?",other,position));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_position_sport_level_rules SET maximum_index=20 WHERE position_id=?",position));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_position_sport_level_rules SET minimum_index=11 WHERE position_id=?",position));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_position_sport_level_rules SET minimum_index=NULL WHERE position_id=?",position));
        assertEquals(0,rule(c,t).at("/selection/minimum/index").asInt());
    }
    @Test void omittedUnretiredRequirementMustBeClearedBeforeSportChange()throws Exception{
        var c=account();long s=sport(),t=configured(c,s);var b=recruitmentBody();b.put("expectedVersion",3);b.put("positions",List.of(Map.of("code","DEV","title","合成队长","targetCount",1,"skills",List.of()),Map.of("code","ALT","title","合成空岗位","targetCount",2,"skills",List.of())));
        data(c.send("PUT",recruitment(t),b,true,key()));String alt=positionPath(t).replace("/DEV/","/ALT/");data(c.send("PUT",alt,simple(4,"ANY"),true,key()));
        b=recruitmentBody();b.put("expectedVersion",5);b.put("omittedPositionCodes",List.of("ALT"));data(c.send("PUT",recruitment(t),b,true,key()));
        assertFalse(data(c.send("GET",alt,null,false,null)).get("draftEnabled").asBoolean());assertEquals(409,c.send("PUT",path(t),sportBody(6,null),true,key()).statusCode());
        data(c.send("PUT",alt,simple(6,"UNKNOWN"),true,key()));data(c.send("PUT",path(t),sportBody(7,null),true,key()));
    }
    @Test void disabledParentCanBeReadAndClearedButNotSubmitted()throws Exception{
        var c=account();long s=sport(),t=configured(c,s);data(c.send("PUT",positionPath(t),simple(3,"ANY"),true,key()));db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s);
        assertFalse(rule(c,t).at("/sport/enabled").asBoolean());assertEquals(409,c.send("POST",submissions(t),Map.of("expectedVersion",4,"eligibilityAcknowledged",true),true,key()).statusCode());
        data(c.send("PUT",positionPath(t),simple(4,"UNKNOWN"),true,key()));data(c.send("PUT",path(t),sportBody(5,null),true,key()));
    }
    @Test void staleVersionAndMissingProjectDoNotCreateRequirement()throws Exception{
        var c=account();long t=prepared(c);assertEquals(409,c.send("PUT",positionPath(t),simple(2,"ANY"),true,key()).statusCode());long s=sport();data(c.send("PUT",path(t),sportBody(2,s),true,key()));
        assertEquals(409,c.send("PUT",positionPath(t),simple(2,"ANY"),true,key()).statusCode());assertEquals("UNKNOWN",rule(c,t).get("mode").asText());
    }
    @Test void incompleteEnabledScaleCannotBeUsedEvenWhenChosenEndpointsExist()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s);db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id=? AND level_index=19",scale);
        assertEquals(409,c.send("PUT",positionPath(t),requirement(3,"RANGE",false,scale,0,18,null),true,key()).statusCode());assertEquals("UNKNOWN",rule(c,t).get("mode").asText());
    }
    @Test void captainAvailableScaleIsMinimalScopedAndDoesNotReadPersonalLevels()throws Exception{
        var c=account();long s=sport(),t=configured(c,s);String url=positionPath(t)+"/available-scale";
        assertTrue(data(c.send("GET",url,null,false,null)).get("scale").isNull());long scale=scale(s);
        var available=data(c.send("GET",url,null,false,null));assertEquals(Long.toString(s),available.get("sportId").asText());assertEquals(3,available.get("teamVersion").asLong());assertEquals(20,available.at("/scale/levels").size());assertEquals(Long.toString(scale),available.at("/scale/id").asText());
        assertEquals(Set.of("teamId","teamVersion","positionId","positionCode","sportId","scale"),available.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_level_preferences WHERE user_id=?",Integer.class,c.user));
        for(var other:List.of(account(),account("ADMIN"),account("MODERATOR")))assertEquals(404,other.send("GET",url,null,false,null).statusCode());
        var guest=new Client();assertEquals(401,guest.send("GET",url,null,false,null).statusCode());assertEquals(400,c.send("GET",url+"?sportId="+s,null,false,null).statusCode());
        db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",scale);assertTrue(data(c.send("GET",url,null,false,null)).get("scale").isNull());
        db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s);assertEquals(409,c.send("GET",url,null,false,null).statusCode());
    }
    @Test void availableScaleRejectsIncompleteDefinitionAndPendingOrOmittedContext()throws Exception{
        var c=account();long s=sport(),scale=scale(s),t=configured(c,s);String url=positionPath(t)+"/available-scale";
        db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id=? AND level_index=19",scale);assertEquals(409,c.send("GET",url,null,false,null).statusCode());
        db.update("INSERT INTO matching_sport_scale_levels VALUES(?,19,'L_19','合成等级19')",scale);
        submitAt(c,t,3);assertEquals(409,c.send("GET",url,null,false,null).statusCode());
    }
    final List<Long> sportIds=new ArrayList<>();
    String path(long team){return "/me/teams/"+team+"/sport-draft";}
    long sport(){long id=insert("INSERT INTO matching_sports(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成球类',TRUE,1,?,?)","T_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));sportIds.add(id);return id;}
    Map<String,Object> sportBody(long version,Long id){var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",version);b.put("mode",id==null?"UNKNOWN":"SELECTED");b.put("sportId",id==null?null:id.toString());return b;}
    JsonNode draft(Client c,long team)throws Exception{return data(c.send("GET",path(team),null,false,null));}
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
        for(long sport:sportIds){db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id IN (SELECT id FROM matching_sport_level_scales WHERE sport_id=?)",sport);db.update("DELETE FROM matching_sport_level_scales WHERE sport_id=?",sport);db.update("DELETE FROM matching_sport_position_events WHERE sport_id=?",sport);db.update("DELETE FROM matching_sport_positions WHERE sport_id=?",sport);db.update("DELETE FROM matching_sports WHERE id=?",sport);}
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}

}
