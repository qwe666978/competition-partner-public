package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.domain.PreparedMatch;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.MatchingExperienceMapper;
import com.competitionpartner.modules.matching.service.*;
import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.util.AopTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real HTTP writes and MySQL reads. Source/role fixtures are synthetic, not human verification. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.teams.actions-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000",
    "app.experience-matching-settings.reads-per-minute=1000","app.experience-matching-settings.writes-per-minute=1000",
    "app.position-experience-draft.reads-per-minute=1000"})
class MatchingExperienceIT extends ExperienceApiSupport {
    @Autowired MatchingPreparationService preparation;
    @MockitoSpyBean ExperienceMatchingService experience;
    @MockitoSpyBean MatchingExperienceMapper personal;
    @MockitoSpyBean AuthorizedMatchingFeatures featureReader;
    @MockitoBean Clock clock;
    static final Instant NOW=Instant.parse("2026-12-02T03:00:00Z");
    static final String SETTINGS="/me/experience-matching-settings";
    long series,event,scope,revision;
    record Scenario(Client captain,Client viewer,long team,long submission,long position) {}

    @BeforeEach void source()throws Exception {
        when(clock.instant()).thenReturn(NOW);when(clock.millis()).thenReturn(NOW.toEpochMilli());when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        var owner=account();
        series=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,?,'合成非真实主办方')",owner.user,"合成经验特征-"+key());
        event=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'synthetic','合成届次')",series,owner.user);
        scope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,owner.user);
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'合成经验赛事（非真实）','TECHNOLOGY','TEAM',2,5,'ONLINE','UTC','APPROVED',?)",scope,owner.user,Timestamp.from(NOW.plusSeconds(3600)));
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);
    }
    long insert(String sql,Object... args){var h=new GeneratedKeyHolder();db.update(c->{var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);return p;},h);return h.getKey().longValue();}
    String teamPath(long team){return "/me/teams/"+team;}
    Scenario scenario(String mode,Integer expected)throws Exception {
        var captain=account();
        var create=Map.of("expectedCompetitionRevisionId",revision,"name","合成队伍（非真实）","goal","测试经验特征","capacity",3,"recruitmentDeadline",NOW.plusSeconds(1800).toString(),"eligibilityAcknowledged",true);
        long team=data(captain.send("POST","/competitions/"+scope+"/teams",create,key(),true),200).get("id").asLong();
        var draft=Map.of("expectedVersion",1,"content",create,"cooperationMode","ONLINE","captainPositionCode","DEV","positions",List.of(Map.of("code","DEV","title","合成开发岗位","targetCount",3,"skills",List.of())));
        data(captain.send("PUT",teamPath(team)+"/recruitment-draft",draft,key(),true),200);
        var rule=new LinkedHashMap<String,Object>();rule.put("mode",mode);rule.put("expectedCount",expected);
        data(captain.send("PUT",teamPath(team)+"/position-experience-draft",Map.of("expectedVersion",2,"positions",List.of(Map.of("positionCode","DEV","experienceRequirement",rule))),key(),true),200);
        long teamVersion=db.queryForObject("SELECT version FROM teams WHERE id=?",Long.class,team);
        long submission=data(captain.send("POST",teamPath(team)+"/recruitment-submissions",Map.of("expectedVersion",teamVersion,"eligibilityAcknowledged",true),key(),true),200).get("id").asLong();
        var roleHolder=account();db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'MODERATOR')",roleHolder.user);
        // A role change revokes the old session. Authenticate a fresh client with the new roles.
        var reviewer=new Client();reviewer.user=roleHolder.user;reviewer.token();
        data(reviewer.send("POST","/auth/login",Map.of("email",roleHolder.email,"password",password),null,true),200);reviewer.token();
        String task="/admin/team-recruitment-submissions/"+submission;
        data(reviewer.send("POST",task+"/claim",Map.of("expectedVersion",1),key(),true),200);
        data(reviewer.send("POST",task+"/approve",Map.of("expectedVersion",2,"reason","自动化审核夹具，非人工核验","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true)),key(),true),200);
        long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,team);
        return new Scenario(captain,account(),team,submission,position);
    }
    PreparedMatch prepare(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow();}
    BigDecimal e(PreparedMatch p){return p.result().parts().stream().filter(v->v.feature()==Feature.EXPERIENCE).findFirst().orElseThrow().value();}
    void equalE(String expected,Scenario s){assertEquals(0,new BigDecimal(expected).compareTo(e(prepare(s))));}
    Map<String,Object> grantBody(long version,boolean use,boolean display,String... zeros){return Map.of("policyVersion","EXPERIENCE_MATCHING_SETTINGS_V1","expectedVersion",version,"useForMatching",use,"displaySummary",display,"zeroExperienceDomains",List.of(zeros),"confirmed",true);}
    void grant(Client c,boolean use,boolean display,String... zeros)throws Exception {
        long version=data(c.send("GET",SETTINGS,null,null,false),200).get("version").asLong();
        data(c.send("PUT",SETTINGS,grantBody(version,use,display,zeros),key(),true),200);
    }
    String claim(Client c,String category)throws Exception {var body=content();body.put("categoryCode",category);return data(c.create(body,key()),201).get("id").asText();}
    void move(Client c,String id,long version,String category)throws Exception {var body=updateBody(version,"合成领域修订");((Map<String,Object>)body.get("content")).put("categoryCode",category);data(c.send("PATCH","/me/experiences/"+id,body,key(),true),200);}

    @Test void missingIsNotZeroButExplicitZeroHasKnownCoverage()throws Exception {
        var s=scenario("EXPECTED",4);assertNull(e(prepare(s)));grant(s.viewer,true,false);assertNull(e(prepare(s)));
        grant(s.viewer,true,false,"TECHNOLOGY");equalE("0",s);
        assertEquals(0,new BigDecimal(".10").compareTo(prepare(s).result().coverage()));
        grant(s.viewer,true,false);assertNull(e(prepare(s)));assertEquals(0,prepare(s).result().coverage().signum());
    }
    @Test void onlyCurrentSameDomainOwnerRootsCountNotRevisionHistory()throws Exception {
        var s=scenario("EXPECTED",4);grant(s.viewer,true,false);
        String first=claim(s.viewer,"TECHNOLOGY");claim(s.viewer,"TECHNOLOGY");claim(s.viewer,"ACADEMIC");claim(s.captain,"TECHNOLOGY");
        data(patch(s.viewer,first,1,"合成标题修订",key()),200);equalE(".5",s);
        claim(s.viewer,"TECHNOLOGY");claim(s.viewer,"TECHNOLOGY");claim(s.viewer,"TECHNOLOGY");equalE("1",s);
    }
    @Test void newClaimInvalidatesZeroAndMovingLastClaimOutDoesNotInventZero()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,false,"TECHNOLOGY");equalE("0",s);
        String id=claim(s.viewer,"TECHNOLOGY");equalE(".5",s);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM experience_matching_zero_domains WHERE user_id=? AND category_code='TECHNOLOGY'",Integer.class,s.viewer.user));
        move(s.viewer,id,1,"ARTS");assertNull(e(prepare(s)));
        move(s.viewer,id,2,"TECHNOLOGY");equalE(".5",s);
    }
    @Test void otherGrantsNeverAuthorizeExperienceCounts()throws Exception {
        var s=scenario("EXPECTED",2);claim(s.viewer,"TECHNOLOGY");
        db.update("INSERT INTO user_matching_consents(user_id,version,use_skills,use_common_time,use_goals,use_preferences,display_skills,display_common_time,display_goals,display_preferences,updated_at) VALUES(?,1,TRUE,TRUE,TRUE,TRUE,TRUE,TRUE,TRUE,TRUE,?)",s.viewer.user,Timestamp.from(NOW));
        clearInvocations(personal);assertNull(e(prepare(s)));verify(personal,never()).currentCount(anyLong(),anyString());
        grant(s.viewer,false,false);clearInvocations(personal);assertNull(e(prepare(s)));verify(personal,never()).currentCount(anyLong(),anyString());
    }
    @Test void onlyUseAuthorizesCalculationButNeitherGrantPublishesE()throws Exception {
        var s=scenario("EXPECTED",2);claim(s.viewer,"TECHNOLOGY");
        grant(s.viewer,true,false);equalE(".5",s);assertFalse(prepare(s).displayable().contains(Feature.EXPERIENCE));
        grant(s.viewer,true,true);equalE(".5",s);assertFalse(prepare(s).displayable().contains(Feature.EXPERIENCE));
        grant(s.viewer,false,false);clearInvocations(personal);assertNull(e(prepare(s)));verify(personal,never()).currentCount(anyLong(),anyString());
    }
    @Test void historicalGrantReceiptCannotReauthorizeARevokedFeature()throws Exception {
        var s=scenario("EXPECTED",2);claim(s.viewer,"TECHNOLOGY");var body=grantBody(0,true,false);String originalKey=key();
        var receipt=data(s.viewer.send("PUT",SETTINGS,body,originalKey,true),200);equalE(".5",s);grant(s.viewer,false,false);
        assertEquals(receipt,data(s.viewer.send("PUT",SETTINGS,body,originalKey,true),200));assertNull(e(prepare(s)));
    }
    @Test void unlimitedNeedsNoPrivateFactsOrPermission()throws Exception {
        var s=scenario("UNLIMITED",null);clearInvocations(personal);equalE("1",s);verifyNoInteractions(personal);
        assertNull(prepare(s).result().rawScore());assertEquals(Group.NEEDS_CONFIRMATION,prepare(s).result().group());
    }
    @Test void missingFrozenRequirementDoesNotReadPrivateFactsEvenIfDraftHasExpectedCount()throws Exception {
        var s=scenario("UNKNOWN",null);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");
        db.update("INSERT INTO team_position_experience_drafts(position_id,mode,expected_count) VALUES(?,'EXPECTED',1)",s.position);
        clearInvocations(personal);assertNull(e(prepare(s)));verifyNoInteractions(personal);
    }
    @Test void privateDraftCannotReplaceApprovedExperienceRequirement()throws Exception {
        var s=scenario("EXPECTED",4);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");
        db.update("UPDATE team_position_experience_drafts SET expected_count=1 WHERE position_id=?",s.position);equalE(".25",s);
    }
    @Test void onlyTheApprovedCompetitionDomainChoosesTheCount()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");
        for(String domain:List.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS")){
            db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",domain,revision);
            if(!domain.equals("TECHNOLOGY"))assertNull(e(prepare(s)));else equalE(".5",s);
            clearInvocations(personal);prepare(s);verify(personal).currentCount(s.viewer.user,domain);
        }
    }
    @Test void unsupportedOrBlockedOrStaleSourcesNeverReadExperienceFacts()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");
        for(String domain:List.of("SPORTS","ESPORTS","OTHER")){
            db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",domain,revision);clearInvocations(personal);
            assertEquals(!domain.equals("OTHER")?Group.NEEDS_CONFIRMATION:Group.DOMAIN_UNSUPPORTED,prepare(s).result().group());verifyNoInteractions(personal);
        }
        db.update("UPDATE competition_revisions SET category_code='TECHNOLOGY' WHERE id=?",revision);
        db.update("INSERT INTO user_blocks VALUES(?,?,?)",s.viewer.user,s.captain.user,Timestamp.from(NOW));clearInvocations(personal);
        assertTrue(preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());verifyNoInteractions(personal);
        db.update("DELETE FROM user_blocks WHERE owner_user_id=?",s.viewer.user);
        db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",scope);clearInvocations(personal);
        assertTrue(preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());verifyNoInteractions(personal);
    }
    @Test void invalidAccountOrAgeStopsBeforeExperienceReading()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",s.viewer.user);clearInvocations(personal);
        assertThrows(ApiException.class,()->prepare(s));verifyNoInteractions(personal);
        db.update("UPDATE users SET status='DISABLED',age_band='ADULT' WHERE id=?",s.viewer.user);
        assertThrows(ApiException.class,()->prepare(s));verifyNoInteractions(personal);
    }
    @Test void knownHardFailureStopsBeforeExperienceReading()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");
        db.update("INSERT INTO team_submission_position_cooperation_rules(submission_id,position_id,mode) VALUES(?,?,'ONLINE_ONLY')",s.submission,s.position);
        db.update("INSERT INTO user_cooperation_preferences(user_id,version,mode,use_for_matching,display_summary,updated_at) VALUES(?,1,'OFFLINE_ONLY',TRUE,FALSE,?)",s.viewer.user,Timestamp.from(NOW));
        clearInvocations(personal);var result=prepare(s);
        assertEquals(Group.EXCLUDED,result.result().group());assertNull(e(result));verifyNoInteractions(personal);
        verify(featureReader,never()).read(anyLong(),anyLong(),anyLong(),anyList(),any(),any(),any(),any());
        assertEquals(0,result.result().coverage().signum());assertTrue(result.memberVersions().isEmpty());
        assertTrue(result.displayable().isEmpty());assertNull(result.time());
        for(String code:List.of("HARD_SKILLS","COMMON_TIME_MINIMUM","OFFICIAL_ELIGIBILITY"))
            assertEquals(HardState.UNKNOWN,result.result().hardChecks().stream().filter(c->c.code().equals(code)).findFirst().orElseThrow().state());
    }
    @Test void unknownAndPassingCooperationDoNotSuppressPermittedFeatures()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");equalE(".5",s);
        db.update("INSERT INTO team_submission_position_cooperation_rules(submission_id,position_id,mode) VALUES(?,?,'ONLINE_ONLY')",s.submission,s.position);
        db.update("INSERT INTO user_cooperation_preferences(user_id,version,mode,use_for_matching,display_summary,updated_at) VALUES(?,1,'ONLINE_ONLY',TRUE,FALSE,?)",s.viewer.user,Timestamp.from(NOW));
        equalE(".5",s);
        db.update("UPDATE user_cooperation_preferences SET mode='OFFLINE_ONLY' WHERE user_id=?",s.viewer.user);
        assertNull(e(prepare(s)));
        db.update("UPDATE user_cooperation_preferences SET mode='ONLINE_ONLY' WHERE user_id=?",s.viewer.user);
        equalE(".5",s);
    }
    @Test void knownCooperationFailureDoesNotDependOnAnUnrelatedSoftReader()throws Exception {
        var s=scenario("EXPECTED",2);
        db.update("INSERT INTO team_submission_position_cooperation_rules(submission_id,position_id,mode) VALUES(?,?,'ONLINE_ONLY')",s.submission,s.position);
        db.update("INSERT INTO user_cooperation_preferences(user_id,version,mode,use_for_matching,display_summary,updated_at) VALUES(?,1,'OFFLINE_ONLY',TRUE,FALSE,?)",s.viewer.user,Timestamp.from(NOW));
        var target=(AuthorizedMatchingFeatures)AopTestUtils.getUltimateTargetObject(featureReader);
        doThrow(new IllegalStateException("synthetic unused soft reader failure")).when(target).read(anyLong(),anyLong(),anyLong(),anyList(),any(),any(),any(),any());
        assertEquals(Group.EXCLUDED,prepare(s).result().group());
        verify(featureReader,never()).read(anyLong(),anyLong(),anyLong(),anyList(),any(),any(),any(),any());
    }
    @Test void currentHttpPreviewRemainsSevenFieldsWithoutPrivateCountsScoresOrCoverage()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,true);claim(s.viewer,"TECHNOLOGY");
        long version=db.queryForObject("SELECT submitted_version FROM team_recruitment_submissions WHERE id=?",Long.class,s.submission);
        var view=data(s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion="+version,null,null,false),200);
        assertEquals(Set.of("teamId","recruitmentVersion","positionCode","evaluatedAt","ruleVersion","status","message"),view.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals("NEEDS_CONFIRMATION",view.get("status").asText());assertNull(prepare(s).result().rawScore());
        assertFalse(view.toString().contains("experience"));assertFalse(view.toString().contains("TECHNOLOGY"));
        var guest=new Client();assertEquals(401,guest.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion="+version,null,null,false).statusCode());
    }
    @Test void repeatedInternalReadHasNoWriteSideEffects()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");
        long version=db.queryForObject("SELECT version FROM teams WHERE id=?",Long.class,s.team);
        int events=db.queryForObject("SELECT COUNT(*) FROM experience_matching_events WHERE user_id=?",Integer.class,s.viewer.user);
        int requests=db.queryForObject("SELECT COUNT(*) FROM experience_matching_requests WHERE user_id=?",Integer.class,s.viewer.user);
        int notifications=db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope);
        assertEquals(prepare(s),prepare(s));
        assertEquals(version,db.queryForObject("SELECT version FROM teams WHERE id=?",Long.class,s.team));
        assertEquals(events,db.queryForObject("SELECT COUNT(*) FROM experience_matching_events WHERE user_id=?",Integer.class,s.viewer.user));
        assertEquals(requests,db.queryForObject("SELECT COUNT(*) FROM experience_matching_requests WHERE user_id=?",Integer.class,s.viewer.user));
        assertEquals(notifications,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_requests WHERE scope_id=?",Integer.class,scope));
    }
    @Test void standaloneReaderCannotRunWithoutCallerTransaction() {
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->experience.read(1,1,1,Domain.TECHNOLOGY));
    }
    void duringCountRead(Scenario s,Callable<Void> committedChange,String first,String next)throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        var target=(ExperienceMatchingService)AopTestUtils.getUltimateTargetObject(experience);
        // Preparation has already established its MySQL RR snapshot before entering this service.
        doAnswer(i->{entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("controlled timeout");return i.callRealMethod();})
            .when(target).read(s.viewer.user,s.submission,s.position,Domain.TECHNOLOGY);
        Future<PreparedMatch> pending=null;
        try{pending=pool.submit(()->prepare(s));assertTrue(entered.await(10,TimeUnit.SECONDS));committedChange.call();}
        finally{release.countDown();try{if(pending!=null)assertEquals(0,new BigDecimal(first).compareTo(e(pending.get(20,TimeUnit.SECONDS))));}finally{pool.shutdownNow();}}
        if(next==null)assertNull(e(prepare(s)));else equalE(next,s);
    }
    @Test void readSnapshotIsConsistentAndNextReadSeesRevocation()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");
        duringCountRead(s,()->{grant(s.viewer,false,false);return null;},".5",null);
    }
    @Test void readSnapshotIsConsistentAndNextReadSeesNewCurrentClaim()throws Exception {
        var s=scenario("EXPECTED",2);grant(s.viewer,true,false);claim(s.viewer,"TECHNOLOGY");
        duringCountRead(s,()->{claim(s.viewer,"TECHNOLOGY");return null;},".5","1");
    }

    @AfterEach void sourceCleanup(){
        reset(personal);
        for(long u:users){
            db.update("DELETE FROM user_blocks WHERE owner_user_id=? OR target_user_id=?",u,u);
            for(String t:List.of("experience_matching_requests","experience_matching_events","experience_matching_zero_domains","experience_matching_settings","user_matching_consents"))db.update("DELETE FROM "+t+" WHERE user_id=?",u);
            db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",u);
        }
        if(scope==0)return;
        db.update("UPDATE teams SET approved_submission_id=NULL,recruitment_edit_base_id=NULL WHERE scope_id=?",scope);
        String teams="SELECT id FROM teams WHERE scope_id="+scope;
        db.update("DELETE e FROM team_recruitment_review_events e JOIN team_recruitment_submissions s ON s.id=e.submission_id WHERE s.scope_id=?",scope);
        db.update("DELETE FROM notifications WHERE scope_id=?",scope);db.update("DELETE FROM active_memberships WHERE scope_id=?",scope);
        db.update("DELETE FROM team_position_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_events WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_memberships WHERE scope_id=?",scope);
        db.update("DELETE s FROM team_submission_skills s JOIN team_recruitment_submissions r ON r.id=s.submission_id WHERE r.scope_id=?",scope);
        db.update("DELETE FROM team_submission_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_recruitment_submissions WHERE scope_id=?",scope);
        db.update("DELETE FROM team_draft_events WHERE team_id IN ("+teams+")");db.update("DELETE s FROM team_position_skills s JOIN team_positions p ON p.id=s.position_id WHERE p.team_id IN ("+teams+")");
        db.update("DELETE FROM team_positions WHERE team_id IN ("+teams+")");db.update("DELETE FROM team_revisions WHERE team_id IN ("+teams+")");db.update("DELETE FROM teams WHERE scope_id=?",scope);
        db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",scope);db.update("DELETE FROM competition_revisions WHERE scope_id=?",scope);
        db.update("DELETE FROM competition_scopes WHERE id=?",scope);db.update("DELETE FROM competition_events WHERE id=?",event);db.update("DELETE FROM competition_series WHERE id=?",series);
    }
}
