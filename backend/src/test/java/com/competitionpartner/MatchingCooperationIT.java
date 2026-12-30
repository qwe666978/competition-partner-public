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

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.domain.*;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.service.MatchingPreparationService;
import com.competitionpartner.modules.matching.mapper.MatchingPreparationMapper;
import com.competitionpartner.modules.user.mapper.MatchingProfileMapper;
import java.math.BigDecimal;
/** Synthetic SQL fixtures do not verify real competitions or human approval. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000","app.position-time-draft.reads-per-minute=1000"})
class MatchingCooperationIT {
    @MockitoSpyBean MatchingPreparationService matchingService;
    @Autowired com.competitionpartner.modules.matching.service.MatchingCandidateService candidateService;
    @MockitoSpyBean com.competitionpartner.modules.matching.mapper.MatchingCooperationMapper cooperationFacts;
    @MockitoSpyBean MatchingPreparationMapper matchingFacts;
    @MockitoSpyBean MatchingProfileMapper matchingProfiles;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.AuthorizedMatchingFeatures assembler;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.CooperationMatchingService cooperation;
    record Scenario(Client captain,Client viewer,long team,long submission,long skill) {}
    Scenario scenario()throws Exception {
        var captain=account();long team=prepared(captain);
        long skill=db.queryForObject("SELECT id FROM skills WHERE enabled=TRUE AND domain='TECHNOLOGY' ORDER BY id LIMIT 1",Long.class);
        db.update("INSERT INTO team_position_skills(position_id,skill_id,required_level,importance,hard_required) SELECT id,?,5,2,FALSE FROM team_positions WHERE team_id=? AND code='DEV'",skill,team);
        long submission=submitAt(captain,team,2).get("id").asLong();approve(account("MODERATOR"),submission);
        return new Scenario(captain,account(),team,submission,skill);
    }
    PreparedMatch prepare(Scenario s){return matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow();}
    BigDecimal value(PreparedMatch result,Feature feature){return result.result().parts().stream().filter(p->p.feature()==feature).findFirst().orElseThrow().value();}
    HardState hard(PreparedMatch result,String code){return result.result().hardChecks().stream().filter(p->p.code().equals(code)).findFirst().orElseThrow().state();}
    void grant(long user,boolean use,boolean display) {
        db.update("INSERT INTO user_matching_consents(user_id,version,use_skills,use_common_time,use_goals,use_preferences,display_skills,display_common_time,display_goals,display_preferences,updated_at) VALUES(?,1,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE version=version+1,use_skills=VALUES(use_skills),use_common_time=VALUES(use_common_time),use_goals=VALUES(use_goals),use_preferences=VALUES(use_preferences),display_skills=VALUES(display_skills),display_common_time=VALUES(display_common_time),display_goals=VALUES(display_goals),display_preferences=VALUES(display_preferences)",user,use,use,use,use,display,display,display,display,Timestamp.from(NOW));
    }
    void level(long user,long skill,int level){db.update("INSERT INTO user_skills(user_id,skill_id,level) VALUES(?,?,?) ON DUPLICATE KEY UPDATE level=VALUES(level)",user,skill,level);}
    void knownSkills(Scenario s){grant(s.viewer.user,true,true);grant(s.captain.user,true,true);level(s.viewer.user,s.skill,4);level(s.captain.user,s.skill,2);}
    void tag(long user,String kind,String code){db.update("INSERT INTO user_preference_tags(user_id,kind,code) VALUES(?,?,?)",user,kind,code);}
    void frozenTag(Scenario s,String kind,String code){db.update("INSERT INTO team_submission_matching_tags(submission_id,team_id,kind,code) VALUES(?,?,?,?)",s.submission,s.team,kind,code);}
    void time(Scenario s,String mode,Double hours,boolean hard) {
        db.update("UPDATE competition_revisions SET registration_closes_at=? WHERE id=?",Timestamp.from(NOW.plus(Duration.ofDays(28))),revision);
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",Timestamp.from(NOW.plus(Duration.ofDays(28))),s.submission);
        db.update("INSERT INTO team_submission_position_time_rules(submission_id,position_id,sync_mode,weekly_hours,hard_minimum) SELECT ?,id,?,?,? FROM team_positions WHERE team_id=? AND code='DEV'",s.submission,mode,hours,hard,s.team);
        db.update("UPDATE user_match_preferences SET time_zone='UTC' WHERE user_id=?",s.viewer.user);
        db.update("INSERT INTO user_availability(user_id,weekday,start_minute,end_minute) VALUES(?,3,600,720)",s.viewer.user);
        db.update("INSERT INTO team_submission_schedules(submission_id,team_id,time_zone) VALUES(?,?,'UTC')",s.submission,s.team);
        db.update("INSERT INTO team_submission_schedule_slots(submission_id,slot_number,weekday,start_minute,end_minute) VALUES(?,0,3,600,720)",s.submission);
    }

    void required(Scenario s,String mode){
        db.update("DELETE FROM team_submission_position_cooperation_rules WHERE submission_id=?",s.submission);
        // Production stores an explicit UNKNOWN declaration as an absent snapshot row.
        if(mode!=null && !mode.equals("UNKNOWN"))db.update("INSERT INTO team_submission_position_cooperation_rules SELECT ?,id,? FROM team_positions WHERE team_id=? AND code='DEV'",s.submission,mode,s.team);
    }
    void personal(Scenario s,String mode,boolean use,boolean display){
        db.update("INSERT INTO user_cooperation_preferences(user_id,version,mode,use_for_matching,display_summary,updated_at) VALUES(?,1,?,?,?,?) ON DUPLICATE KEY UPDATE version=version+1,mode=VALUES(mode),use_for_matching=VALUES(use_for_matching),display_summary=VALUES(display_summary)",s.viewer.user,mode,use,display,Timestamp.from(NOW));
    }
    @Test void noFrozenDeclarationNeverReadsPersonalModeOrLegacyHybrid()throws Exception{
        var s=scenario();personal(s,"BOTH_ACCEPTED",true,true);db.update("UPDATE team_recruitment_submissions SET cooperation_mode='HYBRID',city_text='合成城市' WHERE id=?",s.submission);clearInvocations(cooperationFacts);
        assertEquals(HardState.UNKNOWN,hard(prepare(s),"COOPERATION_MODE"));verify(cooperationFacts,never()).permitted(anyLong());verify(cooperationFacts,never()).authorizedMode(anyLong());
    }
    @Test void absentOrRevokedUseDoesNotReadStoredPrivateModeEvenWithOldPreferencesConsent()throws Exception{
        var s=scenario();required(s,"ONLINE_ONLY");grant(s.viewer.user,true,true);
        assertEquals(HardState.UNKNOWN,hard(prepare(s),"COOPERATION_MODE"));personal(s,"OFFLINE_ONLY",false,false);clearInvocations(cooperationFacts);
        var r=prepare(s);assertEquals(HardState.UNKNOWN,hard(r,"COOPERATION_MODE"));assertNull(value(r,Feature.LOCATION));verify(cooperationFacts,never()).authorizedMode(anyLong());
    }
    @Test void realMatrixUsesFrozenRoleAndAuthorizedPersonalDeclaration()throws Exception{
        var s=scenario();String[] roles={"ONLINE_ONLY","OFFLINE_ONLY","BOTH_REQUIRED","EITHER"};String[] people={"ONLINE_ONLY","OFFLINE_ONLY","BOTH_ACCEPTED"};boolean[][] pass={{true,false,true},{false,true,true},{false,false,true},{true,true,true}};
        for(int i=0;i<roles.length;i++){required(s,roles[i]);for(int j=0;j<people.length;j++){personal(s,people[j],true,false);var r=prepare(s);assertEquals(pass[i][j]?HardState.PASS:HardState.FAIL,hard(r,"COOPERATION_MODE"),roles[i]+people[j]);assertEquals(pass[i][j]?Group.NEEDS_CONFIRMATION:Group.EXCLUDED,r.result().group());assertNull(r.result().rawScore());assertNull(r.result().displayScore());}}
    }
    @Test void authorizedUnknownIsNotSatisfiedAndDisplayGrantIsNotRequiredToCompute()throws Exception{
        var s=scenario();required(s,"EITHER");personal(s,"UNKNOWN",true,true);assertEquals(HardState.UNKNOWN,hard(prepare(s),"COOPERATION_MODE"));personal(s,"ONLINE_ONLY",true,false);assertEquals(HardState.PASS,hard(prepare(s),"COOPERATION_MODE"));assertTrue(prepare(s).displayable().isEmpty());
    }
    @Test void privateDraftCannotChangeFrozenRequirement()throws Exception{
        var s=scenario();personal(s,"ONLINE_ONLY",true,false);db.update("INSERT INTO team_position_cooperation_drafts SELECT id,'ONLINE_ONLY' FROM team_positions WHERE team_id=?",s.team);assertEquals(HardState.UNKNOWN,hard(prepare(s),"COOPERATION_MODE"));assertNull(value(prepare(s),Feature.LOCATION));required(s,"OFFLINE_ONLY");assertEquals(HardState.FAIL,hard(prepare(s),"COOPERATION_MODE"));assertNull(value(prepare(s),Feature.LOCATION));
    }
    @Test void revocationAndModeChangeTakeEffectOnNextReadWithoutDiscoveryOrInvitation()throws Exception{
        var s=scenario();required(s,"ONLINE_ONLY");personal(s,"ONLINE_ONLY",true,false);assertEquals(HardState.PASS,hard(prepare(s),"COOPERATION_MODE"));assertEquals(BigDecimal.ONE,value(prepare(s),Feature.LOCATION));
        data(s.viewer.send("PUT","/me/cooperation-preference",Map.of("expectedVersion",1,"mode","ONLINE_ONLY","useForMatching",false,"displaySummary",false),true,null));assertEquals(HardState.UNKNOWN,hard(prepare(s),"COOPERATION_MODE"));assertNull(value(prepare(s),Feature.LOCATION));personal(s,"OFFLINE_ONLY",true,false);assertEquals(HardState.FAIL,hard(prepare(s),"COOPERATION_MODE"));assertNull(value(prepare(s),Feature.LOCATION));
    }
    @Test void unsupportedDomainsAndBlockedContextsDoNotReadNewPersonalValues()throws Exception{
        var s=scenario();required(s,"ONLINE_ONLY");personal(s,"ONLINE_ONLY",true,true);
        for(String category:List.of("SPORTS","ESPORTS","OTHER")){db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",category,revision);clearInvocations(cooperationFacts);assertEquals(!category.equals("OTHER")?Group.NEEDS_CONFIRMATION:Group.DOMAIN_UNSUPPORTED,prepare(s).result().group());verify(cooperationFacts,never()).permitted(anyLong());verify(cooperationFacts,never()).authorizedMode(anyLong());}
        db.update("UPDATE competition_revisions SET category_code='TECHNOLOGY' WHERE id=?",revision);db.update("INSERT INTO user_blocks VALUES(?,?,?)",s.viewer.user,s.captain.user,Timestamp.from(NOW));clearInvocations(cooperationFacts);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());verify(cooperationFacts,never()).permitted(anyLong());
    }
    @Test void previewKeepsSevenFieldsAndNoPrivateValuesOrScores()throws Exception{
        var s=scenario();required(s,"BOTH_REQUIRED");personal(s,"ONLINE_ONLY",true,true);long version=db.queryForObject("SELECT submitted_version FROM team_recruitment_submissions WHERE id=?",Long.class,s.submission);
        var path="/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion="+version;var r=data(s.viewer.send("GET",path,null,false,null));assertEquals("EXCLUDED",r.get("status").asText());assertEquals(7,r.size());assertFalse(r.toString().contains("ONLINE_ONLY"));assertFalse(r.has("score"));personal(s,"BOTH_ACCEPTED",true,false);assertEquals("NEEDS_CONFIRMATION",data(s.viewer.send("GET",path,null,false,null)).get("status").asText());
    }
    @Test void repeatedEvaluationHasNoWriteOrMemberSideEffects()throws Exception{
        var s=scenario();required(s,"ONLINE_ONLY");personal(s,"ONLINE_ONLY",true,true);long version=db.queryForObject("SELECT version FROM teams WHERE id=?",Long.class,s.team);int notes=db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope);assertEquals(prepare(s),prepare(s));assertEquals(version,db.queryForObject("SELECT version FROM teams WHERE id=?",Long.class,s.team));assertEquals(notes,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope));assertEquals(0,count("team_requests",s.team));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_cooperation_preference_events WHERE user_id=?",Integer.class,s.viewer.user));
    }
    @Test void repeatableReadKeepsSingleSnapshotAndNextRequestSeesRevocation()throws Exception{
        var s=scenario();required(s,"ONLINE_ONLY");personal(s,"ONLINE_ONLY",true,false);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        var target=(com.competitionpartner.modules.matching.service.AuthorizedMatchingFeatures)AopTestUtils.getUltimateTargetObject(assembler);
        doAnswer(i->{entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("controlled timeout");return i.callRealMethod();}).when(target).read(eq(s.viewer.user),eq(s.team),eq(s.submission),anyList(),any(),any(),any(),any());
        Future<PreparedMatch> pending=null;try{pending=pool.submit(()->prepare(s));assertTrue(entered.await(10,TimeUnit.SECONDS));db.update("UPDATE user_cooperation_preferences SET version=2,use_for_matching=FALSE,display_summary=FALSE WHERE user_id=?",s.viewer.user);}finally{release.countDown();try{if(pending!=null){var r=pending.get(20,TimeUnit.SECONDS);assertEquals(HardState.PASS,hard(r,"COOPERATION_MODE"));assertEquals(BigDecimal.ONE,value(r,Feature.LOCATION));}}finally{pool.shutdownNow();}}
        assertEquals(HardState.UNKNOWN,hard(prepare(s),"COOPERATION_MODE"));assertNull(value(prepare(s),Feature.LOCATION));
    }
    @Test void onlineLocationUsesOnlyExplicitOnlineRoleAndAuthorizedAcceptanceAcrossFourDomains()throws Exception {
        var s=scenario();required(s,"ONLINE_ONLY");
        for(String domain:List.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS")) {
            db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",domain,revision);
            for(String mode:List.of("ONLINE_ONLY","BOTH_ACCEPTED")) {
                personal(s,mode,true,false);var r=prepare(s);
                assertEquals(BigDecimal.ONE,value(r,Feature.LOCATION));assertEquals(0,new BigDecimal(".10").compareTo(r.result().coverage()));
                assertEquals(Group.NEEDS_CONFIRMATION,r.result().group());assertNull(r.result().rawScore());assertNull(r.result().displayScore());
                assertFalse(r.displayable().contains(Feature.LOCATION));
            }
        }
        personal(s,"BOTH_ACCEPTED",true,true);assertEquals(BigDecimal.ONE,value(prepare(s),Feature.LOCATION));assertFalse(prepare(s).displayable().contains(Feature.LOCATION));
    }
    @Test void nonOnlineOrUnknownRoleAndLegacyCityTextNeverInventLocationFeature()throws Exception {
        var s=scenario();personal(s,"BOTH_ACCEPTED",true,true);
        db.update("UPDATE team_recruitment_submissions SET cooperation_mode='ONLINE',city_text='同一合成城市' WHERE id=?",s.submission);
        for(String mode:Arrays.asList(null,"UNKNOWN","OFFLINE_ONLY","BOTH_REQUIRED","EITHER")) {
            required(s,mode);assertNull(value(prepare(s),Feature.LOCATION),String.valueOf(mode));
        }
        required(s,"ONLINE_ONLY");personal(s,"UNKNOWN",true,true);assertNull(value(prepare(s),Feature.LOCATION));
    }
    @Test void knownHardFailuresSkipOnlineLocationEvenWhenAuthorized()throws Exception {
        for(String failure:List.of("COOPERATION","SKILL","TIME")) {
            var s=scenario();required(s,"ONLINE_ONLY");personal(s,"ONLINE_ONLY",true,true);
            if(failure.equals("COOPERATION"))personal(s,"OFFLINE_ONLY",true,true);
            else if(failure.equals("SKILL")){knownSkills(s);db.update("UPDATE team_submission_skills SET hard_required=TRUE WHERE submission_id=?",s.submission);}
            else{grant(s.viewer.user,true,true);time(s,"REQUIRED",2.25,true);}
            clearInvocations(cooperation);var r=prepare(s);
            assertEquals(Group.EXCLUDED,r.result().group(),failure);assertNull(value(r,Feature.LOCATION));
            verify(cooperation,never()).onlineLocation(anyLong(),anyLong(),anyLong(),any());
        }
    }
    @Test void positiveOnlineLocationNeverLeaksThroughHttpPreviewOrGrantsGuestAccess()throws Exception {
        var s=scenario();required(s,"ONLINE_ONLY");personal(s,"ONLINE_ONLY",true,true);assertEquals(BigDecimal.ONE,value(prepare(s),Feature.LOCATION));
        long version=db.queryForObject("SELECT submitted_version FROM team_recruitment_submissions WHERE id=?",Long.class,s.submission);
        String path="/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion="+version;
        var r=data(s.viewer.send("GET",path,null,false,null));
        assertEquals(Set.of("teamId","recruitmentVersion","positionCode","evaluatedAt","ruleVersion","status","message"),r.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals("NEEDS_CONFIRMATION",r.get("status").asText());assertFalse(r.toString().contains("ONLINE_ONLY"));
        assertEquals(401,new Client().send("GET",path,null,false,null).statusCode());
    }
    @Test void onlineLocationReaderCannotRunWithoutCallerTransaction() {
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->cooperation.onlineLocation(1,1,1,Domain.TECHNOLOGY));
    }
    String matching(long team){return "/me/teams/"+team+"/matching-draft";}
    void expand(Scenario s){
        db.update("UPDATE competition_revisions SET max_members=100 WHERE id=?",revision);
        db.update("UPDATE team_revisions SET capacity=20 WHERE team_id=?",s.team);
        db.update("UPDATE team_recruitment_submissions SET capacity=20 WHERE id=?",s.submission);
        db.update("UPDATE team_positions SET target_count=1 WHERE team_id=?",s.team);
        db.update("UPDATE team_submission_positions SET target_count=1 WHERE submission_id=?",s.submission);
        for(int n=1;n<20;n++){
            long p=insert("INSERT INTO team_positions(team_id,code,title,target_count) VALUES(?,?,?,1)",s.team,"P"+n,"合成岗位"+n);
            db.update("INSERT INTO team_submission_positions(submission_id,team_id,position_id,code,title,target_count) VALUES(?,?,?,?,?,1)",s.submission,s.team,p,"P"+n,"合成岗位"+n);
        }
    }
    void isolateCandidates(long actor){db.update("INSERT IGNORE INTO user_blocks(owner_user_id,target_user_id,created_at) SELECT ?,captain_id,? FROM teams WHERE scope_id<>? AND captain_id<>?",actor,Timestamp.from(NOW),scope,actor);}
    @Test void candidateScanStopsAtFiftyAndEmptyPageContinuesAfterLastCheckedPosition()throws Exception{
        var a=scenario();var b=scenario();var c=scenario();isolateCandidates(a.viewer.user);for(var s:List.of(a,b,c)){expand(s);db.update("INSERT INTO user_blocks VALUES(?,?,?)",s.captain.user,a.viewer.user,Timestamp.from(NOW));}
        clearInvocations(matchingService);
        var first=candidateService.read(a.viewer.user,null,null,null);
        assertTrue(first.items().isEmpty());assertTrue(first.hasMore());assertNotNull(first.nextCursor());
        verify(matchingService,times(50)).prepareForPreview(eq(a.viewer.user),anyLong(),anyLong(),anyString());
        db.update("DELETE FROM user_blocks WHERE target_user_id=?",a.viewer.user);
        var rest=candidateService.read(a.viewer.user,null,null,first.nextCursor());assertFalse(rest.hasMore());assertTrue(rest.items().size()<=20);assertFalse(rest.items().isEmpty());
        var page=candidateService.read(a.viewer.user,null,null,null);assertEquals(20,page.items().size());assertTrue(page.hasMore());
        var next=candidateService.read(a.viewer.user,null,null,page.nextCursor());
        var ids=new HashSet<String>();for(var item:page.items())assertTrue(ids.add(item.preview().teamId()+"/"+item.preview().positionCode()));
        for(var item:next.items())assertTrue(ids.add(item.preview().teamId()+"/"+item.preview().positionCode()));
    }
    @Test void candidateHttpFiltersHardFailureAndKeepsOnlyPublicMetadataAndSevenFieldPreview()throws Exception{
        var s=scenario();isolateCandidates(s.viewer.user);String path="/me/matches/positions?categoryCode=TECHNOLOGY";
        var page=data(s.viewer.send("GET",path,null,false,null));assertEquals(1,page.get("items").size());
        var item=page.get("items").get(0);assertEquals(7,item.get("preview").size());assertEquals("NEEDS_CONFIRMATION",item.get("preview").get("status").asText());
        assertFalse(page.has("total"));assertFalse(page.toString().contains("rawScore"));assertFalse(page.toString().contains("consentVersion"));
        required(s,"ONLINE_ONLY");personal(s,"OFFLINE_ONLY",true,true);assertTrue(data(s.viewer.send("GET",path,null,false,null)).get("items").isEmpty());
        assertEquals(401,new Client().send("GET",path,null,false,null).statusCode());
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",s.viewer.user);assertEquals(403,s.viewer.send("GET",path,null,false,null).statusCode());
    }
    @Test void candidateCursorBindsSortAndCategoryAndRejectsOperatorParameters()throws Exception{
        var s=scenario();var t=scenario();isolateCandidates(s.viewer.user);expand(s);expand(t);
        var first=candidateService.read(s.viewer.user,"DEADLINE_ASC","TECHNOLOGY",null);assertTrue(first.hasMore());
        String cursor=first.nextCursor();assertFalse(candidateService.read(s.viewer.user,"DEADLINE_ASC","TECHNOLOGY",cursor).hasMore());
        // 已有电竞独立的开关测试。这里分别核对跨领域游标和始终不支持的领域。
        for(String query:List.of("sort=APPROVED_DESC&categoryCode=TECHNOLOGY&cursor="+cursor,
                "sort=DEADLINE_ASC&cursor="+cursor, "sort=DEADLINE_ASC&categoryCode=SPORTS&cursor="+cursor,
                "cursor=broken","sort=x","categoryCode=OTHER","userId=1","sort=APPROVED_DESC&sort=DEADLINE_ASC"))
            assertEquals(400,s.viewer.send("GET","/me/matches/positions?"+query,null,false,null).statusCode(),query);
        db.update("UPDATE teams SET recruitment_status='CLOSED' WHERE id IN (?,?)",s.team,t.team);
        assertTrue(candidateService.read(s.viewer.user,null,null,null).items().isEmpty());
    }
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
        var c=new Client();c.token();String email="matching-cooperation-"+key()+"@example.invalid";
        c.user=Long.parseLong(data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化匹配适配测试","ageBand","ADULT"),true,null)).get("id").asText());users.add(c.user);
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
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化团队赛事（非真实）','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,owner.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);
    }
    @AfterEach void cleanup(){
        for(long user:users)db.update("DELETE FROM user_blocks WHERE owner_user_id=? OR target_user_id=?",user,user);
        if(scope!=0){db.update("UPDATE teams SET approved_submission_id=NULL,recruitment_edit_base_id=NULL WHERE scope_id=?",scope);String teams="SELECT id FROM teams WHERE scope_id="+scope;
            db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions s ON s.id=e.submission_id WHERE s.scope_id=?",scope);
            db.update("DELETE FROM team_position_events WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM notifications WHERE scope_id=?",scope);db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);
            db.update("DELETE e FROM team_request_events e JOIN team_requests r ON r.id=e.request_id WHERE r.scope_id=?",scope);db.update("DELETE p FROM pending_team_requests p JOIN team_requests r ON r.id=p.request_id WHERE r.scope_id=?",scope);db.update("DELETE FROM team_requests WHERE scope_id=?",scope);
            db.update("DELETE FROM team_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);
            db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.team_id IN ("+teams+")");db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_recruitment_submissions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_draft_events WHERE team_id IN ("+teams+")");db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+teams+")");db.update("DELETE FROM team_positions WHERE team_id IN ("+teams+")");
            db.update("DELETE FROM team_revisions WHERE team_id IN ("+teams+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
            db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);db.update("DELETE FROM competition_scopes WHERE id=?",scope);db.update("DELETE FROM competition_events WHERE id=?",event);db.update("DELETE FROM competition_series WHERE id=?",series);
        }
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}
}
