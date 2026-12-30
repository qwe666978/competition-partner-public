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
class MatchingPreparationIT {
    @Autowired MatchingPreparationService matchingService;
    @MockitoSpyBean MatchingPreparationMapper matchingFacts;
    @MockitoSpyBean MatchingProfileMapper matchingProfiles;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.AuthorizedMatchingFeatures assembler;
    @MockitoSpyBean com.competitionpartner.modules.team.mapper.TeamMatchingTagsMapper matchingTags;
    @MockitoSpyBean com.competitionpartner.modules.team.mapper.TeamScheduleMapper matchingSchedules;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.ExperienceMatchingService experience;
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
    @Test void defaultConsentReadsNoSkillOrTimeValuesAndNeverProducesTotal()throws Exception{
        var s=scenario();level(s.viewer.user,s.skill,5);clearInvocations(matchingFacts,matchingProfiles);var r=prepare(s);
        assertEquals(Group.NEEDS_CONFIRMATION,r.result().group());assertEquals(0,r.result().coverage().signum());assertNull(r.result().rawScore());assertNull(r.result().displayScore());assertTrue(r.result().supportingReasons().isEmpty());assertTrue(r.displayable().isEmpty());
        verify(matchingFacts,never()).levels(anyLong());verify(matchingProfiles,never()).availability(anyLong());verify(matchingProfiles,never()).root(anyLong());verify(matchingProfiles,never()).tags(anyLong(),anyString());
    }
    @Test void realGrantRevocationAffectsNextReadAndDoesNotNeedDiscoverabilityOrInvitation()throws Exception{
        var s=scenario();knownSkills(s);assertNotNull(value(prepare(s),Feature.SKILL));
        data(s.viewer.send("PUT","/me/matching-consent",Map.of("expectedVersion",1,"useFields",List.of(),"displayFields",List.of()),true,null));
        clearInvocations(matchingFacts);var revoked=prepare(s);assertNull(value(revoked,Feature.SKILL));assertEquals(2,revoked.consentVersion());verify(matchingFacts,never()).levels(anyLong());
    }
    @Test void usesMaximumAuthorizedMemberCoverageNotSumAndKeepsVersionsInternal()throws Exception{
        var s=scenario();knownSkills(s);var member=account();member(member,s.team);grant(member.user,true,true);level(member.user,s.skill,3);
        var r=prepare(s);assertEquals(0,new BigDecimal("0.5").compareTo(value(r,Feature.SKILL)));assertEquals(2,r.memberVersions().size());assertTrue(r.displayable().contains(Feature.SKILL));assertEquals(s.submission,r.submissionId());assertEquals(revision,r.sourceRevisionId());assertEquals(NOW,r.evaluatedAt());assertEquals(0,r.profileVersion());
    }
    @Test void oneMemberWithoutConsentMakesCoverageUnknownRatherThanZero()throws Exception{
        var s=scenario();knownSkills(s);var m=account();member(m,s.team);level(m.user,s.skill,5);clearInvocations(matchingFacts);var r=prepare(s);assertNull(value(r,Feature.SKILL));assertFalse(r.displayable().contains(Feature.SKILL));verify(matchingFacts,never()).levels(m.user);
    }
    @Test void memberAgeOrStatusChangeDoesNotUseStaleConsent()throws Exception{
        var s=scenario();knownSkills(s);db.update("UPDATE users SET age_band='TEEN' WHERE id=?",s.captain.user);clearInvocations(matchingFacts);assertNull(value(prepare(s),Feature.SKILL));verify(matchingFacts,never()).levels(s.captain.user);
    }
    @Test void missingCandidateSkillIsUnknownNotKnownZero()throws Exception{
        var s=scenario();grant(s.viewer.user,true,true);grant(s.captain.user,true,true);level(s.captain.user,s.skill,3);db.update("UPDATE team_submission_skills SET hard_required=TRUE WHERE submission_id=?",s.submission);var r=prepare(s);assertNull(value(r,Feature.SKILL));assertEquals(HardState.UNKNOWN,hard(r,"HARD_SKILLS"));assertNull(r.result().displayScore());
    }
    @Test void knownHardSkillFailureExcludesEvenWithOtherUnknowns()throws Exception{
        var s=scenario();knownSkills(s);db.update("UPDATE team_submission_skills SET hard_required=TRUE WHERE submission_id=?",s.submission);var r=prepare(s);assertEquals(Group.EXCLUDED,r.result().group());assertEquals(HardState.FAIL,hard(r,"HARD_SKILLS"));assertNull(r.result().rawScore());assertTrue(r.result().supportingReasons().isEmpty());
        assertNull(value(r,Feature.SKILL));assertEquals(0,r.result().coverage().signum());
        assertTrue(r.memberVersions().isEmpty());assertTrue(r.displayable().isEmpty());assertNull(r.time());
        assertEquals(HardState.PASS,hard(r,"COMMON_TIME_MINIMUM"));
        verify(matchingFacts,never()).members(anyLong());verify(matchingFacts,never()).levels(s.captain.user);
        verify(matchingProfiles,never()).tags(anyLong(),anyString());verify(matchingProfiles,never()).availability(anyLong());
    }
    @Test void failingHardSkillDoesNotReadEvenExplicitlyRequiredSchedules()throws Exception {
        var s=scenario();knownSkills(s);time(s,"REQUIRED",1.0,true);
        db.update("UPDATE team_submission_skills SET hard_required=TRUE WHERE submission_id=?",s.submission);
        clearInvocations(matchingFacts,matchingProfiles);var r=prepare(s);
        assertEquals(Group.EXCLUDED,r.result().group());assertEquals(HardState.UNKNOWN,hard(r,"COMMON_TIME_MINIMUM"));
        assertNull(r.time());assertEquals(0,r.result().coverage().signum());assertEquals(0,r.profileVersion());assertEquals(1,r.consentVersion());
        verify(matchingFacts).levels(s.viewer.user);verify(matchingFacts,never()).members(anyLong());
        verify(matchingProfiles,never()).tags(anyLong(),anyString());verify(matchingProfiles,never()).root(anyLong());verify(matchingProfiles,never()).availability(anyLong());
    }
    @Test void unknownHardSkillIsNotFailureAndStillUsesPermittedGoals()throws Exception {
        var s=scenario();grant(s.viewer.user,true,false);grant(s.captain.user,true,false);
        db.update("UPDATE team_submission_skills SET hard_required=TRUE WHERE submission_id=?",s.submission);
        tag(s.viewer.user,"GOAL","AWARD");frozenTag(s,"GOAL","AWARD");
        var r=prepare(s);assertEquals(HardState.UNKNOWN,hard(r,"HARD_SKILLS"));assertEquals(Group.NEEDS_CONFIRMATION,r.result().group());
        assertEquals(0,BigDecimal.ONE.compareTo(value(r,Feature.GOAL)));assertNull(r.result().rawScore());
    }
    @Test void satisfyingHardSkillStillReadsAuthorizedMemberCoverage()throws Exception {
        var s=scenario();knownSkills(s);level(s.viewer.user,s.skill,5);
        db.update("UPDATE team_submission_skills SET hard_required=TRUE WHERE submission_id=?",s.submission);
        clearInvocations(matchingFacts);var r=prepare(s);
        assertEquals(HardState.PASS,hard(r,"HARD_SKILLS"));assertNotNull(value(r,Feature.SKILL));
        verify(matchingFacts).members(s.team);verify(matchingFacts).levels(s.captain.user);
        assertEquals(Group.NEEDS_CONFIRMATION,r.result().group());assertNull(r.result().rawScore());
    }
    @Test void goalPreferenceAndTimeAreActuallyAssembledButQualificationRemainsUnknown()throws Exception{
        var s=scenario();knownSkills(s);tag(s.viewer.user,"GOAL","AWARD");tag(s.viewer.user,"COOPERATION","ASYNC");frozenTag(s,"GOAL","AWARD");frozenTag(s,"COOPERATION","ASYNC");time(s,"REQUIRED",2.5,false);
        var r=prepare(s);assertEquals(0,BigDecimal.ONE.compareTo(value(r,Feature.GOAL)));assertEquals(0,BigDecimal.ONE.compareTo(value(r,Feature.PREFERENCE)));assertEquals(0,new BigDecimal("0.8").compareTo(value(r,Feature.TIME)));assertEquals(0,new BigDecimal("2").compareTo(r.time().weeklyOverlapHours()));assertEquals(0,new BigDecimal(".80").compareTo(r.result().coverage()));assertEquals(Group.NEEDS_CONFIRMATION,r.result().group());assertNull(r.result().rawScore());assertNull(value(r,Feature.EXPERIENCE));assertNull(value(r,Feature.LOCATION));
    }
    @Test void timeHardMinimumUsesActualWeeklyOverlapAndNoRounding()throws Exception{
        var s=scenario();grant(s.viewer.user,true,false);time(s,"REQUIRED",2.25,true);var r=prepare(s);assertEquals(HardState.FAIL,hard(r,"COMMON_TIME_MINIMUM"));assertEquals(Group.EXCLUDED,r.result().group());
        db.update("UPDATE team_submission_position_time_rules SET weekly_hours=2 WHERE submission_id=?",s.submission);assertEquals(HardState.PASS,hard(prepare(s),"COMMON_TIME_MINIMUM"));
    }
    @Test void noOverlapIsKnownZeroAndRevokingTimeMakesHardConstraintUnknown()throws Exception{
        var s=scenario();grant(s.viewer.user,true,true);time(s,"REQUIRED",2.0,true);db.update("UPDATE user_availability SET weekday=4 WHERE user_id=?",s.viewer.user);var r=prepare(s);assertEquals(0,r.time().weeklyOverlapHours().signum());assertNull(value(r,Feature.TIME));assertEquals(HardState.FAIL,hard(r,"COMMON_TIME_MINIMUM"));
        db.update("UPDATE user_matching_consents SET use_common_time=FALSE,display_common_time=FALSE,version=2 WHERE user_id=?",s.viewer.user);clearInvocations(matchingProfiles);r=prepare(s);assertNull(value(r,Feature.TIME));assertEquals(HardState.UNKNOWN,hard(r,"COMMON_TIME_MINIMUM"));verify(matchingProfiles,never()).availability(anyLong());
    }
    @Test void failingHardTimeReadsOnlyNecessarySchedulesAndNoSoftFacts()throws Exception {
        var s=scenario();knownSkills(s);time(s,"REQUIRED",2.25,true);
        tag(s.viewer.user,"GOAL","AWARD");frozenTag(s,"GOAL","AWARD");
        clearInvocations(matchingFacts,matchingProfiles,matchingTags,matchingSchedules,experience);var r=prepare(s);
        assertEquals(Group.EXCLUDED,r.result().group());assertEquals(HardState.PASS,hard(r,"HARD_SKILLS"));
        assertEquals(HardState.FAIL,hard(r,"COMMON_TIME_MINIMUM"));assertEquals(HardState.UNKNOWN,hard(r,"OFFICIAL_ELIGIBILITY"));
        assertEquals(0,new BigDecimal("2").compareTo(r.time().weeklyOverlapHours()));
        assertEquals(0,r.result().coverage().signum());assertNull(r.result().rawScore());assertNull(r.result().displayScore());
        assertTrue(r.memberVersions().isEmpty());assertTrue(r.displayable().isEmpty());assertEquals(0,r.profileVersion());assertEquals(1,r.consentVersion());
        for(var part:r.result().parts())assertNull(part.value());
        verify(matchingProfiles).root(s.viewer.user);verify(matchingProfiles).availability(s.viewer.user);
        verify(matchingSchedules).submittedZone(s.submission);verify(matchingSchedules).submittedSlots(s.submission);
        verify(matchingFacts,never()).levels(anyLong());verify(matchingFacts,never()).members(anyLong());verify(matchingFacts,never()).profileVersion(anyLong());
        verify(matchingProfiles,never()).tags(anyLong(),anyString());verifyNoInteractions(matchingTags,experience);
    }
    @Test void missingHardTimeRemainsUnknownAndStillReadsPermittedSoftFacts()throws Exception {
        var s=scenario();knownSkills(s);time(s,"REQUIRED",2.0,true);
        db.update("DELETE FROM user_availability WHERE user_id=?",s.viewer.user);
        tag(s.viewer.user,"GOAL","AWARD");frozenTag(s,"GOAL","AWARD");
        clearInvocations(matchingFacts,matchingProfiles,matchingSchedules);var r=prepare(s);
        assertEquals(HardState.UNKNOWN,hard(r,"COMMON_TIME_MINIMUM"));assertEquals(Group.NEEDS_CONFIRMATION,r.result().group());
        assertEquals(0,BigDecimal.ONE.compareTo(value(r,Feature.GOAL)));assertNotNull(value(r,Feature.SKILL));assertNull(value(r,Feature.TIME));assertNull(r.result().rawScore());
        verify(matchingFacts).members(s.team);verify(matchingProfiles).availability(s.viewer.user);verify(matchingSchedules).submittedSlots(s.submission);
    }
    @Test void satisfyingHardTimeReusesCalculationAndPreservesSoftFeatures()throws Exception {
        var s=scenario();knownSkills(s);level(s.viewer.user,s.skill,5);
        db.update("UPDATE team_submission_skills SET hard_required=TRUE WHERE submission_id=?",s.submission);
        time(s,"REQUIRED",2.0,true);tag(s.viewer.user,"GOAL","AWARD");frozenTag(s,"GOAL","AWARD");
        clearInvocations(matchingFacts,matchingProfiles,matchingSchedules);var r=prepare(s);
        assertEquals(HardState.PASS,hard(r,"COMMON_TIME_MINIMUM"));assertEquals(HardState.PASS,hard(r,"HARD_SKILLS"));
        assertEquals(0,BigDecimal.ONE.compareTo(value(r,Feature.TIME)));assertEquals(0,BigDecimal.ONE.compareTo(value(r,Feature.GOAL)));assertNotNull(value(r,Feature.SKILL));
        assertEquals(Group.NEEDS_CONFIRMATION,r.result().group());assertNull(r.result().rawScore());
        verify(matchingFacts).levels(s.viewer.user);verify(matchingFacts).levels(s.captain.user);verify(matchingFacts).members(s.team);
        verify(matchingProfiles).availability(s.viewer.user);verify(matchingSchedules).submittedZone(s.submission);verify(matchingSchedules).submittedSlots(s.submission);
    }
    @Test void asyncRequiresBothExplicitPreferencesAndTimePermission()throws Exception{
        var s=scenario();grant(s.viewer.user,true,true);time(s,"NOT_REQUIRED",null,false);frozenTag(s,"COOPERATION","ASYNC");assertNull(value(prepare(s),Feature.TIME));tag(s.viewer.user,"COOPERATION","ASYNC");assertEquals(0,BigDecimal.ONE.compareTo(value(prepare(s),Feature.TIME)));
        db.update("UPDATE user_matching_consents SET use_preferences=FALSE,display_preferences=FALSE WHERE user_id=?",s.viewer.user);assertNull(value(prepare(s),Feature.TIME));
    }
    @Test void privateDraftChangesAndMissingOldSnapshotsNeverSupplyFrozenValues()throws Exception{
        var s=scenario();grant(s.viewer.user,true,true);tag(s.viewer.user,"GOAL","AWARD");frozenTag(s,"GOAL","AWARD");db.update("INSERT INTO team_matching_draft_tags(team_id,kind,code) VALUES(?,'GOAL','LEARNING')",s.team);db.update("INSERT INTO team_schedule_drafts(team_id,time_zone) VALUES(?,'UTC')",s.team);
        var r=prepare(s);assertEquals(0,BigDecimal.ONE.compareTo(value(r,Feature.GOAL)));assertNull(value(r,Feature.TIME));
    }
    @Test void usePermissionDoesNotImplyDisplayPermission()throws Exception{
        var s=scenario();knownSkills(s);grant(s.viewer.user,true,false);var r=prepare(s);assertNotNull(value(r,Feature.SKILL));assertTrue(r.displayable().isEmpty());
        grant(s.viewer.user,true,true);grant(s.captain.user,true,false);assertFalse(prepare(s).displayable().contains(Feature.SKILL));
    }
    @Test void sportsEsportsAndOtherDoNotBorrowGeneralSkillsOrReadPersonalValues()throws Exception{
        var s=scenario();knownSkills(s);
        for(String category:List.of("SPORTS","ESPORTS","OTHER")){
            db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",category,revision);clearInvocations(matchingFacts,matchingProfiles);var r=prepare(s);assertEquals(!category.equals("OTHER")?Group.NEEDS_CONFIRMATION:Group.DOMAIN_UNSUPPORTED,r.result().group());assertNull(r.result().rawScore());assertEquals(category.equals("OTHER"),r.result().parts().isEmpty());verify(matchingFacts,never()).levels(anyLong());verify(matchingProfiles,never()).tags(anyLong(),anyString());
        }
    }
    @Test void selfExistingMembershipAndBothBlockDirectionsHideEntireContextBeforeProfileReads()throws Exception{
        var s=scenario();assertTrue(matchingService.prepare(s.captain.user,s.team,s.submission,"DEV").isEmpty());
        for(boolean reverse:List.of(false,true)){long a=reverse?s.captain.user:s.viewer.user,b=reverse?s.viewer.user:s.captain.user;db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,?)",a,b,Timestamp.from(NOW));clearInvocations(matchingFacts);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());verify(matchingFacts,never()).levels(anyLong());db.update("DELETE FROM user_blocks WHERE owner_user_id=? AND target_user_id=?",a,b);}
        member(s.viewer,s.team);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());
    }
    @Test void staleSubmissionForeignPositionAndFullTeamAreNotCandidates()throws Exception{
        var s=scenario();assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission+10000,"DEV").isEmpty());assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"OTHER").isEmpty());member(account(),s.team);member(account(),s.team);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());
    }
    @Test void closedArchivedSuspendedExpiredAndPrivateUnreviewedContextsAreNotRead()throws Exception{
        var s=scenario();
        db.update("UPDATE teams SET recruitment_status='CLOSED' WHERE id=?",s.team);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());db.update("UPDATE teams SET recruitment_status='OPEN' WHERE id=?",s.team);
        db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);
        db.update("UPDATE competition_revisions SET registration_suspension='SUSPENDED' WHERE id=?",revision);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());db.update("UPDATE competition_revisions SET registration_suspension='UNREPORTED' WHERE id=?",revision);
        when(clock.instant()).thenReturn(NOW.plusSeconds(1800));assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());when(clock.instant()).thenReturn(NOW);
        db.update("UPDATE teams SET approved_submission_id=NULL WHERE id=?",s.team);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());
    }
    @Test void badContextAccountsAndAgeCannotUseInternalAdapter()throws Exception{
        var s=scenario();for(String code:List.of("","bad/code","坏编码"))assertEquals(400,assertThrows(ApiException.class,()->matchingService.prepare(s.viewer.user,s.team,s.submission,code)).status().value());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",s.viewer.user);assertEquals(401,assertThrows(ApiException.class,()->prepare(s)).status().value());db.update("UPDATE users SET status='ACTIVE',age_band='TEEN' WHERE id=?",s.viewer.user);assertEquals(403,assertThrows(ApiException.class,()->prepare(s)).status().value());
    }
    @Test void invalidStoredTimezoneFailsClosedInsteadOfInventingAvailability()throws Exception{
        var s=scenario();grant(s.viewer.user,true,true);time(s,"REQUIRED",2.0,false);db.update("UPDATE user_match_preferences SET time_zone='Bad/Zone' WHERE user_id=?",s.viewer.user);assertEquals("MATCH_DATA_INCONSISTENT",assertThrows(ApiException.class,()->prepare(s)).code());
    }
    @Test void defaultNoConsentReadsNoSkillsTagsOrTimeAndDoesNotPublishAnyResult()throws Exception{
        var s=scenario();clearInvocations(matchingFacts,matchingProfiles);var r=prepare(s);assertEquals(0,r.consentVersion());assertEquals(0,r.result().coverage().signum());assertEquals(Group.NEEDS_CONFIRMATION,r.result().group());assertNull(r.result().displayScore());assertTrue(r.displayable().isEmpty());verify(matchingFacts,never()).levels(anyLong());verify(matchingProfiles,never()).root(anyLong());verify(matchingProfiles,never()).tags(anyLong(),anyString());verify(matchingProfiles,never()).availability(anyLong());
    }
    @Test void perPositionCapacityAndFormalRetirementAreCheckedWhileOtherSeatsRemain()throws Exception{
        var c=account();long t=create(c);var b=recruitmentBody();b.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",1,"skills",List.of()),Map.of("code","DESIGN","title","设计","targetCount",2,"skills",List.of())));data(c.send("PUT",recruitment(t),b,true,key()));long id=submitAt(c,t,2).get("id").asLong();approve(account("MODERATOR"),id);var viewer=account();assertTrue(matchingService.prepare(viewer.user,t,id,"DEV").isEmpty());assertTrue(matchingService.prepare(viewer.user,t,id,"DESIGN").isPresent());db.update("UPDATE team_positions SET retired_at=?,draft_enabled=FALSE WHERE team_id=? AND code='DESIGN'",Timestamp.from(NOW),t);assertTrue(matchingService.prepare(viewer.user,t,id,"DESIGN").isEmpty());
    }
    @Test void privateOmissionDoesNotHideStillApprovedPositionButPendingReviewFreezesMatching()throws Exception{
        var s=scenario();db.update("UPDATE team_positions SET draft_enabled=FALSE WHERE team_id=?",s.team);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isPresent());db.update("UPDATE team_positions SET draft_enabled=TRUE WHERE team_id=?",s.team);long version=db.queryForObject("SELECT version FROM teams WHERE id=?",Long.class,s.team);data(s.captain.send("POST",recruitment(s.team)+"/revise",Map.of("expectedVersion",version),true,key()));submitAt(s.captain,s.team,version+1);assertTrue(matchingService.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());
    }
    @Test void repeatedPreparationIsReadOnlyAndCannotBeMutatedByCaller()throws Exception{
        var s=scenario();knownSkills(s);int notes=db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope),events=count("team_events",s.team);long version=db.queryForObject("SELECT version FROM teams WHERE id=?",Long.class,s.team);var first=prepare(s);assertEquals(first,prepare(s));assertThrows(UnsupportedOperationException.class,()->first.memberVersions().clear());assertThrows(UnsupportedOperationException.class,()->first.displayable().clear());assertEquals(notes,db.queryForObject("SELECT COUNT(*) FROM notifications WHERE scope_id=?",Integer.class,scope));assertEquals(events,count("team_events",s.team));assertEquals(version,db.queryForObject("SELECT version FROM teams WHERE id=?",Long.class,s.team));assertEquals(0,count("team_requests",s.team));
    }
    @Test void consistentSnapshotSurvivesConcurrentProfileAndConsentChangeButNextReadSeesRevocation()throws Exception{
        var s=scenario();knownSkills(s);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        var target=(com.competitionpartner.modules.matching.service.AuthorizedMatchingFeatures)AopTestUtils.getUltimateTargetObject(assembler);
        doAnswer(i->{entered.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("controlled latch expired");return i.callRealMethod();}).when(target).read(eq(s.viewer.user),eq(s.team),eq(s.submission),anyList(),any(),any(),any(),any());
        Future<PreparedMatch> read=null;
        try{read=pool.submit(()->prepare(s));assertTrue(entered.await(10,TimeUnit.SECONDS));db.update("UPDATE user_matching_consents SET use_skills=FALSE,display_skills=FALSE,version=2 WHERE user_id=?",s.viewer.user);db.update("UPDATE user_match_preferences SET version=1 WHERE user_id=?",s.viewer.user);level(s.viewer.user,s.skill,1);}
        finally{release.countDown();try{if(read!=null){var r=read.get(20,TimeUnit.SECONDS);assertEquals(1,r.consentVersion());assertEquals(0,r.profileVersion());assertNotNull(value(r,Feature.SKILL));}}finally{pool.shutdownNow();}}
        var next=prepare(s);assertEquals(2,next.consentVersion());assertEquals(1,next.profileVersion());assertNull(value(next,Feature.SKILL));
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
        var c=new Client();c.token();String email="matching-preparation-"+key()+"@example.invalid";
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
