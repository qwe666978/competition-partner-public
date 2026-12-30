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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.esports.enabled=false","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.personal-sport.reads-per-minute=1000","app.personal-sport.writes-per-minute=1000","app.matching-preview.reads-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class SportCandidateApiIT {
    @Autowired com.competitionpartner.modules.matching.service.MatchingCandidateService candidates;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.MatchingPreparationService preparation;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportHardFilter hardFilter;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.PersonalSportMapper personal;
    static final String CONSENT="/me/sport-matching-consent",LIST="/me/matches/positions?categoryCode=SPORTS";
    record Scenario(Client captain,Client viewer,long team,long submission,long sport) {}
    Scenario scenario()throws Exception{return scenario(false);}
    Scenario scenario(boolean separateVacantPosition)throws Exception{
        var c=account();long team=create(c);var draft=recruitmentBody();
        if(separateVacantPosition)draft.put("positions",List.of(Map.of("code","DEV","title","队长岗位","targetCount",1,"skills",List.of()),Map.of("code","HELP","title","合成空缺岗位","targetCount",2,"skills",List.of())));
        data(c.send("PUT",recruitment(team),draft,true,key()));long s=sport();data(c.send("PUT",path(team),sportBody(2,s),true,key()));
        long id=submitAt(c,team,3).get("id").asLong();approve(account("MODERATOR"),id);return new Scenario(c,account(),team,id,s);
    }
    JsonNode page(Client c)throws Exception{return data(c.send("GET",LIST,null,false,null));}
    void grant(Client c,boolean use)throws Exception{long v=data(c.send("GET",CONSENT,null,false,null)).get("version").asLong();data(c.send("PUT",CONSENT,Map.of("expectedVersion",v,"useForMatching",use),true,null));}
    void profile(Client c,String mode,Long... ids)throws Exception{long v=data(c.send("GET","/me/sport-preference",null,false,null)).get("version").asLong();data(c.send("PUT","/me/sport-preference",Map.of("expectedVersion",v,"mode",mode,"sportIds",Arrays.stream(ids).map(Object::toString).toList()),true,null));}
    void expand(Scenario s){
        // Synthetic fixtures test pagination, not real competition capacity or human approval.
        db.update("UPDATE competition_revisions SET max_members=100 WHERE id=?",revision);
        db.update("UPDATE team_revisions SET capacity=20 WHERE team_id=?",s.team);
        db.update("UPDATE team_recruitment_submissions SET capacity=20 WHERE id=?",s.submission);
        db.update("UPDATE team_positions SET target_count=1 WHERE team_id=?",s.team);
        db.update("UPDATE team_submission_positions SET target_count=1 WHERE submission_id=?",s.submission);
        for(int n=1;n<20;n++){
            long p=insert("INSERT INTO team_positions(team_id,code,title,target_count) VALUES(?,?,?,1)",s.team,"P"+n,"合成公开岗位"+n);
            db.update("INSERT INTO team_submission_positions(submission_id,team_id,position_id,code,title,target_count) VALUES(?,?,?,?,?,1)",s.submission,s.team,p,"P"+n,"合成公开岗位"+n);
        }
    }
    @Test void explicitSportsReturnsOnlyPublicMetadataAndSevenFieldPreview()throws Exception{
        var s=scenario();profile(s.viewer,"SELECTED",s.sport);clearInvocations(personal,hardFilter);
        var p=page(s.viewer);assertEquals(4,p.size());assertEquals(1,p.get("items").size());var item=p.get("items").get(0);
        assertEquals(3,item.size());assertEquals(7,item.get("preview").size());assertEquals("NEEDS_CONFIRMATION",item.at("/preview/status").asText());
        assertEquals(Long.toString(s.team),item.at("/preview/teamId").asText());assertEquals(4,item.at("/preview/recruitmentVersion").asLong());
        assertTrue(item.get("teamName").asText().contains("自动化演示"));verifyNoInteractions(personal);
        verify(hardFilter).check(eq(s.viewer.user),eq(s.submission),anyLong(),eq(NOW),any(),any());
        for(String secret:List.of("合成球类","score","rawScore","parts","coverage","profileVersion","consentVersion","sportIds","levelIndex","venueIds"))assertFalse(p.toString().contains(secret),secret);
        assertFalse(p.has("total"));assertTrue(p.get("notice").asText().contains("不是适配度排名"));
    }
    @Test void defaultResultsRemainFourDomainsAndSportsNeedsExplicitFilter()throws Exception{
        var s=scenario();assertEquals(1,page(s.viewer).get("items").size());
        assertTrue(data(s.viewer.send("GET","/me/matches/positions",null,false,null)).get("items").isEmpty());
        for(String domain:List.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS")){
            db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",domain,revision);
            assertEquals(1,data(s.viewer.send("GET","/me/matches/positions",null,false,null)).get("items").size());assertTrue(page(s.viewer).get("items").isEmpty());
        }
    }
    @Test void knownProjectFailuresAreFilteredWhileMissingConsentRemainsPending()throws Exception{
        var s=scenario();assertEquals(1,page(s.viewer).get("items").size());profile(s.viewer,"NONE");grant(s.viewer,true);assertTrue(page(s.viewer).get("items").isEmpty());
        profile(s.viewer,"SELECTED",sport());assertTrue(page(s.viewer).get("items").isEmpty());profile(s.viewer,"SELECTED",s.sport);assertEquals(1,page(s.viewer).get("items").size());
        grant(s.viewer,false);clearInvocations(personal);assertEquals(1,page(s.viewer).get("items").size());verifyNoInteractions(personal);
    }
    @Test void unavailableSourceExpiredRecruitmentAndClosedTeamAreNeverListed()throws Exception{
        var s=scenario();db.update("UPDATE competition_scopes SET approved_revision_id=NULL WHERE id=?",scope);assertTrue(page(s.viewer).get("items").isEmpty());
        db.update("UPDATE competition_scopes SET approved_revision_id=? WHERE id=?",revision,scope);
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.minusSeconds(1)),s.submission);assertTrue(page(s.viewer).get("items").isEmpty());
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusSeconds(1800)),s.submission);
        db.update("UPDATE teams SET recruitment_status='CLOSED' WHERE id=?",s.team);assertTrue(page(s.viewer).get("items").isEmpty());
    }
    @Test void blocksInEitherDirectionCaptainAndExistingScopeMembershipExclude()throws Exception{
        var s=scenario();assertTrue(page(s.captain).get("items").isEmpty());
        db.update("INSERT INTO user_blocks VALUES(?,?,?)",s.captain.user,s.viewer.user,Timestamp.from(NOW));assertTrue(page(s.viewer).get("items").isEmpty());
        db.update("DELETE FROM user_blocks WHERE owner_user_id=?",s.captain.user);db.update("INSERT INTO user_blocks VALUES(?,?,?)",s.viewer.user,s.captain.user,Timestamp.from(NOW));assertTrue(page(s.viewer).get("items").isEmpty());
        db.update("DELETE FROM user_blocks WHERE owner_user_id=?",s.viewer.user);assertEquals(1,page(s.viewer).get("items").size());member(s.viewer,s.team);assertTrue(page(s.viewer).get("items").isEmpty());
    }
    @Test void retiredPositionAndFullTeamAreExcludedByLiveFacts()throws Exception{
        var s=scenario(true);assertEquals(1,page(s.viewer).get("items").size());
        db.update("UPDATE team_positions SET retired_at=?,draft_enabled=FALSE WHERE team_id=? AND code='HELP'",Timestamp.from(NOW),s.team);assertTrue(page(s.viewer).get("items").isEmpty());
        db.update("UPDATE team_positions SET retired_at=NULL,draft_enabled=TRUE WHERE team_id=? AND code='HELP'",s.team);assertEquals(1,page(s.viewer).get("items").size());
        for(int i=0;i<2;i++)member(account(),s.team,"HELP");
        assertTrue(page(s.viewer).get("items").isEmpty());
    }
    @Test void emptySportPageStopsAtFiftyAndResumesAfterLastCheckedRow()throws Exception{
        var a=scenario();var b=scenario();var c=scenario();for(var s:List.of(a,b,c)){expand(s);db.update("INSERT INTO user_blocks VALUES(?,?,?)",s.captain.user,a.viewer.user,Timestamp.from(NOW));}
        clearInvocations(preparation);var first=candidates.read(a.viewer.user,null,"SPORTS",null);assertTrue(first.items().isEmpty());assertTrue(first.hasMore());
        verify(preparation,times(50)).prepareForPreview(eq(a.viewer.user),anyLong(),anyLong(),anyString());
        db.update("DELETE FROM user_blocks WHERE target_user_id=?",a.viewer.user);var rest=candidates.read(a.viewer.user,null,"SPORTS",first.nextCursor());
        assertFalse(rest.hasMore());assertFalse(rest.items().isEmpty());assertTrue(rest.items().size()<=10);
    }
    @Test void twentySportResultsHaveStableContinuationWithoutDuplicates()throws Exception{
        var a=scenario();var b=scenario();expand(a);expand(b);var first=candidates.read(a.viewer.user,"DEADLINE_ASC","SPORTS",null);
        assertEquals(20,first.items().size());assertTrue(first.hasMore());var next=candidates.read(a.viewer.user,"DEADLINE_ASC","SPORTS",first.nextCursor());
        assertEquals(18,next.items().size());assertFalse(next.hasMore());var unique=new HashSet<String>();
        for(var p:List.of(first,next))for(var item:p.items())assertTrue(unique.add(item.preview().teamId()+"/"+item.preview().positionCode()));
    }
    @Test void ordinarySortUsesApprovalThenIdsOrDeadlineNotCompatibility()throws Exception{
        var a=scenario();var b=scenario();db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusSeconds(600)),a.submission);
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plusSeconds(1200)),b.submission);
        var latest=data(a.viewer.send("GET",LIST+"&sort=APPROVED_DESC",null,false,null));assertEquals(Long.toString(b.team),latest.at("/items/0/preview/teamId").asText());
        var deadline=data(a.viewer.send("GET",LIST+"&sort=DEADLINE_ASC",null,false,null));assertEquals(Long.toString(a.team),deadline.at("/items/0/preview/teamId").asText());
    }
    @Test void strictQueriesRejectActorInjectionUnsupportedDomainsAndReboundCursors()throws Exception{
        var s=scenario();String cursor=Base64.getUrlEncoder().withoutPadding().encodeToString(("v1|APPROVED_DESC|SPORTS|"+NOW+"|1|1").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        for(String query:List.of("categoryCode=ESPORTS","categoryCode=OTHER","categoryCode=SPORTS&userId="+s.viewer.user,"categoryCode=SPORTS&categoryCode=TECHNOLOGY","categoryCode=SPORTS&cursor=broken","categoryCode=SPORTS&sort=DEADLINE_ASC&cursor="+cursor,"categoryCode=TECHNOLOGY&cursor="+cursor,"cursor="+cursor))
            assertEquals(query.equals("categoryCode=ESPORTS")?403:400,s.viewer.send("GET","/me/matches/positions?"+query,null,false,null).statusCode(),query);
    }
    @Test void unauthenticatedTeenAndDisabledAccountsCannotReadSportCandidates()throws Exception{
        var s=scenario();assertEquals(401,new Client().send("GET",LIST,null,false,null).statusCode());
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",s.viewer.user);assertEquals(403,s.viewer.send("GET",LIST,null,false,null).statusCode());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",s.viewer.user);assertEquals(401,s.viewer.send("GET",LIST,null,false,null).statusCode());
    }
    @Test void oneReadUsesReadonlyRepeatableSnapshotAndNextReadSeesSourceRemoval()throws Exception{
        var s=scenario();var reached=new CountDownLatch(1);var resume=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(call->{
            assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            assertEquals("REPEATABLE-READ",db.queryForObject("SELECT @@transaction_isolation",String.class));
            reached.countDown();assertTrue(resume.await(15,TimeUnit.SECONDS));return call.callRealMethod();
        }).when(preparation).prepareForPreview(eq(s.viewer.user),eq(s.team),eq(s.submission),eq("DEV"));
        try{
            var request=pool.submit(()->page(s.viewer));assertTrue(reached.await(15,TimeUnit.SECONDS));db.update("UPDATE competition_scopes SET approved_revision_id=NULL WHERE id=?",scope);resume.countDown();
            assertEquals(1,request.get(20,TimeUnit.SECONDS).get("items").size());
            doCallRealMethod().when(preparation).prepareForPreview(anyLong(),anyLong(),anyLong(),anyString());assertTrue(page(s.viewer).get("items").isEmpty());
        }finally{resume.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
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
    long member(Client user,long team){return member(user,team,"DEV");}
    long member(Client user,long team,String code){long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code=?",Long.class,team,code);long member=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at,position_id) VALUES(?,?,?,'MEMBER',?,?)",team,scope,user.user,Timestamp.from(NOW),position);db.update("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) VALUES(?,?,?,?)",scope,user.user,team,member);return member;}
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
        for(long user:users)db.update("DELETE FROM user_blocks WHERE owner_user_id=? OR target_user_id=?",user,user);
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
        for(long user:users){db.update("DELETE FROM user_sport_choices WHERE user_id=?",user);db.update("DELETE FROM user_sport_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_matching_consents WHERE user_id=?",user);}for(long sport:sportIds)db.update("DELETE FROM matching_sports WHERE id=?",sport);
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}


}
