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
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import java.math.BigDecimal;

/** Synthetic SQL fixtures do not verify real competitions or human approval. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.personal-sport.reads-per-minute=1000","app.personal-sport.writes-per-minute=1000","app.personal-sport-positions.reads-per-minute=1000","app.personal-sport-positions.writes-per-minute=1000","app.matching-preview.reads-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class SportPositionMatchingApiIT {
    @Autowired com.competitionpartner.modules.matching.service.MatchingPreparationService preparation;
    @Autowired com.competitionpartner.modules.user.service.SportPositionConsentService consentService;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.PersonalSportMapper personal;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.PersonalSportPositionMapper positions;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.SportPositionConsentMapper positionConsents;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportLevelMatchingService levelChecks;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportTimeMatchingService timeChecks;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportPositionMatchingService positionChecks;
    static final String POSITION_CONSENT="/me/sport-position-matching-consent";
    static final String CONSENT="/me/sport-matching-consent";
    record Scenario(Client captain,Client viewer,long team,long submission,long sport) {}
    long role(long sport){return insert("INSERT INTO matching_sport_positions(sport_id,code,name,enabled,version,created_at,updated_at) VALUES(?,?,'合成私有位置',TRUE,1,?,?)",sport,"ROLE_"+key().replace("-","").toUpperCase(Locale.ROOT),Timestamp.from(NOW),Timestamp.from(NOW));}
    Scenario scenario(String mode,boolean hard)throws Exception{
        var c=account();long team=prepared(c),s=sport();data(c.send("PUT",path(team),sportBody(2,s),true,key()));long p=role(s);
        data(c.send("PUT","/me/teams/"+team+"/positions/DEV/sport-draft",Map.of("expectedVersion",3,"mode",mode,"hardRequired",hard,"sportPositionIds",mode.equals("SELECTED")?List.of(Long.toString(p)):List.of()),true,key()));
        long id=submitAt(c,team,4).get("id").asLong();approve(account("MODERATOR"),id);return new Scenario(c,account(),team,id,s);
    }
    long required(Scenario s){return db.queryForObject("SELECT sport_position_id FROM team_submission_position_sport_choices WHERE submission_id=?",Long.class,s.submission);}
    void positionGrant(Client c,boolean use)throws Exception{long v=data(c.send("GET",POSITION_CONSENT,null,false,null)).get("version").asLong();data(c.send("PUT",POSITION_CONSENT,Map.of("expectedVersion",v,"useForMatching",use),true,null));}
    void positionProfile(Scenario s,String mode,Long... ids)throws Exception{
        String url="/me/sport-position-preferences/"+s.sport;long v=data(s.viewer.send("GET",url,null,false,null)).get("version").asLong();
        data(s.viewer.send("PUT",url,Map.of("expectedVersion",v,"mode",mode,"positionIds",Arrays.stream(ids).map(Object::toString).toList()),true,null));
    }
    void projectReady(Scenario s)throws Exception{profile(s.viewer,"SELECTED",s.sport);grant(s.viewer,true);}
    JsonNode preview(Scenario s)throws Exception{return data(s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=5",null,false,null));}
    String check(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow().result().hardChecks().stream().filter(h->h.code().equals("SPORT_POSITION")).findFirst().orElseThrow().state().name();}
    void grant(Client c,boolean use)throws Exception{long v=data(c.send("GET",CONSENT,null,false,null)).get("version").asLong();data(c.send("PUT",CONSENT,Map.of("expectedVersion",v,"useForMatching",use),true,null));}
    void profile(Client c,String mode,Long... ids)throws Exception{long v=data(c.send("GET","/me/sport-preference",null,false,null)).get("version").asLong();data(c.send("PUT","/me/sport-preference",Map.of("expectedVersion",v,"mode",mode,"sportIds",Arrays.stream(ids).map(Object::toString).toList()),true,null));}

    com.competitionpartner.modules.matching.domain.PreparedMatch preparedMatch(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow();}
    BigDecimal positionValue(Scenario s){return preparedMatch(s).result().parts().stream().filter(p->p.feature()==Feature.POSITION).findFirst().orElseThrow().value();}
    void positionReady(Scenario s)throws Exception{projectReady(s);positionProfile(s,"SELECTED",required(s));positionGrant(s.viewer,true);}
    @Test void internalSoftZeroIsKnownAndIntersectionIsOneWithoutAnOutwardScore()throws Exception{
        var s=scenario("SELECTED",false);positionReady(s);positionProfile(s,"SELECTED",role(s.sport));
        var prepared=preparedMatch(s);var r=prepared.result();var part=r.parts().stream().filter(p->p.feature()==Feature.POSITION).findFirst().orElseThrow();
        assertEquals(BigDecimal.ZERO,part.value());assertEquals(0,part.contribution().signum());assertEquals(0,new BigDecimal("0.25").compareTo(r.coverage()));
        assertFalse(r.missing().contains(Feature.POSITION));assertEquals(Group.NEEDS_CONFIRMATION,r.group());assertNull(r.rawScore());assertNull(r.displayScore());assertTrue(prepared.displayable().isEmpty());assertTrue(r.supportingReasons().isEmpty());
        positionProfile(s,"SELECTED",required(s));assertEquals(BigDecimal.ONE,positionValue(s));var p=preview(s);assertEquals(7,p.size());assertEquals("NEEDS_CONFIRMATION",p.get("status").asText());
        for(String forbidden:List.of("合成私有位置","Rpos","coverage","parts","score","positionIds"))assertFalse(p.toString().contains(forbidden),forbidden);
    }
    @Test void hardMismatchIsExcludedAndNeverInvokesSoftPositionFeature()throws Exception{
        var s=scenario("SELECTED",true);positionReady(s);positionProfile(s,"SELECTED",role(s.sport));clearInvocations(positionChecks);
        var r=preparedMatch(s).result();assertEquals(Group.EXCLUDED,r.group());assertTrue(r.parts().stream().allMatch(p->p.value()==null));
        verify(positionChecks,never()).compatibility(anyLong(),anyLong(),anyLong(),any());assertEquals("EXCLUDED",preview(s).get("status").asText());
    }
    @Test void personalAnyIsOneButDoesNotEnumeratePrivateChoiceLabels()throws Exception{
        var s=scenario("SELECTED",false);positionReady(s);positionProfile(s,"ANY");clearInvocations(positions);
        assertEquals(BigDecimal.ONE,positionValue(s));verify(positions).find(s.viewer.user,s.sport);
        verify(positions,never()).matchingChoices(anyLong(),anyLong());verify(positions,never()).choices(anyLong(),anyLong());
    }
    @Test void revokeMakesPositionFeatureMissingAndKeepsPrivateChoicesAndOtherGrant()throws Exception{
        var s=scenario("SELECTED",false);positionReady(s);assertEquals(BigDecimal.ONE,positionValue(s));positionGrant(s.viewer,false);clearInvocations(positions);
        assertNull(positionValue(s));verifyNoInteractions(positions);
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_sport_position_choices WHERE user_id=?",Integer.class,s.viewer.user));
        assertTrue(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void disabledRequiredOrPersonalReferenceMakesFeatureMissingNotZero()throws Exception{
        var s=scenario("SELECTED",false);positionReady(s);long wanted=required(s);db.update("UPDATE matching_sport_positions SET enabled=FALSE WHERE id=?",wanted);clearInvocations(positions);
        assertNull(positionValue(s));verifyNoInteractions(positions);db.update("UPDATE matching_sport_positions SET enabled=TRUE WHERE id=?",wanted);
        long extra=role(s.sport);positionProfile(s,"SELECTED",wanted,extra);db.update("UPDATE matching_sport_positions SET enabled=FALSE WHERE id=?",extra);assertNull(positionValue(s));
    }
    @Test void featureUsesFrozenSelectedPositionsAndOnlyMinimalOwnProjectChoices()throws Exception{
        var s=scenario("SELECTED",false);positionReady(s);db.update("DELETE FROM team_position_sport_rules WHERE position_id IN (SELECT id FROM team_positions WHERE team_id=?)",s.team);clearInvocations(positions);
        assertEquals(BigDecimal.ONE,positionValue(s));verify(positions).matchingChoices(s.viewer.user,s.sport);
        verify(positions,never()).choices(anyLong(),anyLong());verify(positions,never()).find(eq(s.captain.user),anyLong());
        verify(positions,never()).find(eq(s.viewer.user),longThat(id->id!=s.sport));
    }
    @Test void explicitAnyHasKnownValueWithoutPositionConsentOrPrivateRead()throws Exception{
        var s=scenario("ANY",false);projectReady(s);clearInvocations(positions,positionConsents);
        var p=preparedMatch(s);var r=p.result();var part=r.parts().stream().filter(x->x.feature()==Feature.POSITION).findFirst().orElseThrow();
        assertEquals(BigDecimal.ONE,part.value());assertEquals(0,new BigDecimal("25").compareTo(part.contribution()));
        assertEquals(0,new BigDecimal("0.25").compareTo(r.coverage()));assertFalse(r.missing().contains(Feature.POSITION));
        assertEquals(Group.NEEDS_CONFIRMATION,r.group());assertNull(r.rawScore());assertNull(r.displayScore());
        assertTrue(r.supportingReasons().isEmpty());assertTrue(p.displayable().isEmpty());
        assertEquals("PASS",check(s));verifyNoInteractions(positions,positionConsents);
        var outward=preview(s);assertEquals(7,outward.size());assertFalse(outward.has("score"));assertFalse(outward.has("parts"));
        assertFalse(outward.get("message").asText().contains("不限位置"));verifyNoInteractions(positions,positionConsents);
    }
    @Test void anyRequirementDoesNotReadSavedPositionsOrChangeTheirConsent()throws Exception{
        var s=scenario("ANY",false);projectReady(s);long own=role(s.sport);positionProfile(s,"SELECTED",own);positionGrant(s.viewer,true);
        positionGrant(s.viewer,false);clearInvocations(positions,positionConsents);
        assertEquals(BigDecimal.ONE,positionValue(s));verifyNoInteractions(positions,positionConsents);
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_sport_position_choices WHERE user_id=? AND position_id=?",Integer.class,s.viewer.user,own));
        assertFalse(data(s.viewer.send("GET",POSITION_CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void anyRequirementCannotBypassProjectConsent()throws Exception{
        var s=scenario("ANY",false);profile(s.viewer,"SELECTED",s.sport);clearInvocations(positions,positionConsents);
        assertNull(positionValue(s));verifyNoInteractions(positions,positionConsents);
        grant(s.viewer,true);assertEquals(BigDecimal.ONE,positionValue(s));grant(s.viewer,false);
        clearInvocations(positions,positionConsents);assertNull(positionValue(s));verifyNoInteractions(positions,positionConsents);
    }
    @Test void anyRequirementWithDisabledSportIsMissingAndReadsNoPositionData()throws Exception{
        var s=scenario("ANY",false);projectReady(s);db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s.sport);
        clearInvocations(positions,positionConsents);assertNull(positionValue(s));verifyNoInteractions(positions,positionConsents);
    }
    @Test void anyRequirementStillSkippedWhenAnotherHardConditionFails()throws Exception{
        var s=scenario("ANY",false);profile(s.viewer,"NONE");grant(s.viewer,true);clearInvocations(positions,positionConsents,positionChecks);
        var r=preparedMatch(s).result();assertEquals(Group.EXCLUDED,r.group());assertTrue(r.parts().stream().allMatch(x->x.value()==null));
        verify(positionChecks,never()).compatibility(anyLong(),anyLong(),anyLong(),any());verifyNoInteractions(positions,positionConsents);
    }
    @Test void privateAnyDraftDoesNotOverrideApprovedSelectedRequirement()throws Exception{
        var s=scenario("SELECTED",false);projectReady(s);
        db.update("UPDATE team_position_sport_rules SET mode='ANY',hard_required=FALSE WHERE position_id IN (SELECT id FROM team_positions WHERE team_id=?)",s.team);
        clearInvocations(positions);assertNull(positionValue(s));verifyNoInteractions(positions);
        positionGrant(s.viewer,true);positionProfile(s,"SELECTED",role(s.sport));assertEquals(BigDecimal.ZERO,positionValue(s));
    }
    @Test void approvedAnyIsNotChangedByPrivateSelectedDraft()throws Exception{
        var s=scenario("ANY",false);projectReady(s);
        db.update("UPDATE team_position_sport_rules SET mode='SELECTED',hard_required=FALSE WHERE position_id IN (SELECT id FROM team_positions WHERE team_id=?)",s.team);
        clearInvocations(positions,positionConsents);assertEquals(BigDecimal.ONE,positionValue(s));verifyNoInteractions(positions,positionConsents);
    }
    @Test void laterKnownTimeFailureSkipsPositionFeatureDespiteKnownSoftPreference()throws Exception{
        var s=scenario("SELECTED",false);positionReady(s);
        // Extra synthetic frozen declarations isolate the read gate, not human approval.
        db.update("INSERT INTO team_submission_position_time_rules(submission_id,position_id,sync_mode,weekly_hours,hard_minimum) SELECT ?,id,'REQUIRED',2,TRUE FROM team_positions WHERE team_id=? AND code='DEV' ON DUPLICATE KEY UPDATE sync_mode='REQUIRED',weekly_hours=2,hard_minimum=TRUE",s.submission,s.team);
        db.update("INSERT INTO team_submission_schedules(submission_id,team_id,time_zone) VALUES(?,?,'Etc/UTC')",s.submission,s.team);
        db.update("INSERT INTO team_submission_schedule_slots(submission_id,slot_number,weekday,start_minute,end_minute) VALUES(?,0,3,600,720)",s.submission);
        db.update("UPDATE user_match_preferences SET time_zone='Etc/UTC' WHERE user_id=?",s.viewer.user);
        db.update("INSERT INTO user_availability(user_id,weekday,start_minute,end_minute) VALUES(?,3,800,900)",s.viewer.user);
        db.update("INSERT INTO user_sport_time_matching_consents VALUES(?,1,TRUE,?)",s.viewer.user,Timestamp.from(NOW));
        clearInvocations(positionChecks,positions);var r=preparedMatch(s).result();assertEquals(Group.EXCLUDED,r.group());
        assertTrue(r.hardChecks().stream().anyMatch(c->c.code().equals("SPORT_TIME") && c.state()==HardState.FAIL));
        verify(positionChecks,never()).compatibility(anyLong(),anyLong(),anyLong(),any());verifyNoInteractions(positions);
    }
    @Test void featureCannotReadOutsideTheEstablishedTransaction()throws Exception{
        clearInvocations(positions);
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->positionChecks.compatibility(1,2,3,HardState.PASS));verifyNoInteractions(positions);
    }
    @Test void inFlightPositionSnapshotCanFinishButNextRequestSeesRevocation()throws Exception{
        var s=scenario("SELECTED",false);positionReady(s);var reached=new CountDownLatch(1);var resume=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(call->{var result=call.callRealMethod();reached.countDown();assertTrue(resume.await(15,TimeUnit.SECONDS));return result;})
            .when(timeChecks).check(eq(s.viewer.user),eq(s.submission),anyLong(),any(),any(),any(),any());
        try{
            var first=pool.submit(()->positionValue(s));assertTrue(reached.await(15,TimeUnit.SECONDS));positionGrant(s.viewer,false);resume.countDown();assertEquals(BigDecimal.ONE,first.get(20,TimeUnit.SECONDS));
            doCallRealMethod().when(timeChecks).check(anyLong(),anyLong(),anyLong(),any(),any(),any(),any());clearInvocations(positions);assertNull(positionValue(s));verifyNoInteractions(positions);
        }finally{resume.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void projectAndPositionGrantsRemainIndependentForSoftFeatures()throws Exception{
        var s=scenario("SELECTED",false);profile(s.viewer,"SELECTED",s.sport);positionProfile(s,"SELECTED",required(s));positionGrant(s.viewer,true);clearInvocations(positions);
        assertNull(positionValue(s));verifyNoInteractions(positions);
        grant(s.viewer,true);positionGrant(s.viewer,false);clearInvocations(positions);assertNull(positionValue(s));verifyNoInteractions(positions);
    }






    @Test void privatePositionsNeverReadWithoutIndependentGrant()throws Exception{
        var s=scenario("SELECTED",true);projectReady(s);positionProfile(s,"SELECTED",required(s));clearInvocations(positions);
        assertEquals("UNKNOWN",check(s));var r=preview(s);assertEquals(7,r.size());assertEquals("NEEDS_CONFIRMATION",r.get("status").asText());
        verify(positions,never()).find(anyLong(),anyLong());verify(positions,never()).choices(anyLong(),anyLong());
        assertFalse(r.toString().contains("合成私有位置"));assertFalse(r.has("score"));assertFalse(r.has("hardChecks"));
    }
    @Test void positionGrantDoesNotExpandProjectGrant()throws Exception{
        var s=scenario("SELECTED",true);profile(s.viewer,"SELECTED",s.sport);positionProfile(s,"ANY");positionGrant(s.viewer,true);clearInvocations(positions);
        assertEquals("UNKNOWN",check(s));verify(positions,never()).find(anyLong(),anyLong());
        assertFalse(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void anyRequirementDoesNotReadPrivatePositionOrConsent()throws Exception{
        var s=scenario("ANY",false);clearInvocations(positions);assertEquals("PASS",check(s));
        verify(positions,never()).find(anyLong(),anyLong());verify(positions,never()).choices(anyLong(),anyLong());
        assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());
    }
    @Test void unknownAndNonRequiredPreferencesNeverExclude()throws Exception{
        var s=scenario("SELECTED",false);projectReady(s);positionGrant(s.viewer,true);positionProfile(s,"SELECTED",role(s.sport));clearInvocations(positions);
        long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,s.team);
        assertEquals(HardState.UNKNOWN,positionChecks.check(s.viewer.user,s.submission,position,HardState.PASS).state());verifyNoInteractions(positions);
        assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());verifyNoInteractions(positions);
        assertEquals(0,positionValue(s).signum());verify(positions).find(s.viewer.user,s.sport);verify(positions).matchingChoices(s.viewer.user,s.sport);
        clearInvocations(positions);db.update("DELETE FROM team_submission_position_sport_rules WHERE submission_id=?",s.submission);assertEquals("UNKNOWN",check(s));verifyNoInteractions(positions);
    }
    @Test void unknownAnyMismatchAndIntersectionUseConfirmedMatrix()throws Exception{
        var s=scenario("SELECTED",true);projectReady(s);positionGrant(s.viewer,true);assertEquals("UNKNOWN",check(s));
        positionProfile(s,"ANY");assertEquals("PASS",check(s));positionProfile(s,"SELECTED",role(s.sport));assertEquals("FAIL",check(s));
        var r=preview(s);assertEquals(7,r.size());assertEquals("EXCLUDED",r.get("status").asText());assertTrue(r.get("message").asText().contains("运动位置条件不满足"));assertFalse(r.toString().contains("合成私有位置"));
        positionProfile(s,"SELECTED",required(s));assertEquals("PASS",check(s));assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());
    }
    @Test void failedPositionStopsLevelAndTimeButUnknownVenueDoesNotHideTheFailure()throws Exception{
        var s=scenario("SELECTED",true);projectReady(s);positionGrant(s.viewer,true);positionProfile(s,"SELECTED",role(s.sport));
        clearInvocations(levelChecks,timeChecks);
        var r=preview(s);assertEquals(7,r.size());assertEquals("EXCLUDED",r.get("status").asText());assertTrue(r.get("message").asText().contains("运动位置条件不满足"));
        verifyNoInteractions(levelChecks,timeChecks);
    }
    @Test void anyDisabledRelatedChoiceIsUnknown()throws Exception{
        var s=scenario("SELECTED",true);projectReady(s);positionGrant(s.viewer,true);long other=role(s.sport);positionProfile(s,"SELECTED",required(s),other);
        db.update("UPDATE matching_sport_positions SET enabled=FALSE WHERE id=?",other);assertEquals("UNKNOWN",check(s));
        db.update("UPDATE matching_sport_positions SET enabled=TRUE WHERE id=?",other);db.update("UPDATE matching_sport_positions SET enabled=FALSE WHERE id=?",required(s));clearInvocations(positions);
        assertEquals("UNKNOWN",check(s));verify(positions,never()).find(anyLong(),anyLong());
    }
    @Test void dictionaryRenamingUsesStableIdsWithoutLeakingNames()throws Exception{
        var s=scenario("SELECTED",true);projectReady(s);positionGrant(s.viewer,true);positionProfile(s,"SELECTED",required(s));
        db.update("UPDATE matching_sport_positions SET name='合成改名不得泄露' WHERE id=?",required(s));assertEquals("PASS",check(s));assertFalse(preview(s).toString().contains("合成改名"));
    }
    @Test void revokeStopsNewReadsAndPreservesPrivateData()throws Exception{
        var s=scenario("SELECTED",true);projectReady(s);positionProfile(s,"ANY");positionGrant(s.viewer,true);assertEquals("PASS",check(s));positionGrant(s.viewer,false);clearInvocations(positions);
        assertEquals("UNKNOWN",check(s));verify(positions,never()).find(anyLong(),anyLong());
        assertEquals("ANY",data(s.viewer.send("GET","/me/sport-position-preferences/"+s.sport,null,false,null)).get("mode").asText());
        assertTrue(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_matching_consents WHERE user_id=?",Integer.class,s.viewer.user));
    }
    @Test void strictSelfOnlyConsentAndCsrf()throws Exception{
        var c=account();var initial=data(c.send("GET",POSITION_CONSENT,null,false,null));assertEquals(0,initial.get("version").asLong());assertFalse(initial.get("useForMatching").asBoolean());assertEquals(2,initial.size());
        assertEquals(401,new Client().send("GET",POSITION_CONSENT,null,false,null).statusCode());assertEquals(400,c.send("GET",POSITION_CONSENT+"?userId="+c.user,null,false,null).statusCode());
        assertEquals(403,c.send("PUT",POSITION_CONSENT,Map.of("expectedVersion",0,"useForMatching",true),false,null).statusCode());
        for(Object use:List.of("true",1))assertEquals(400,c.send("PUT",POSITION_CONSENT,Map.of("expectedVersion",0,"useForMatching",use),true,null).statusCode());
        assertEquals(400,c.send("PUT",POSITION_CONSENT,Map.of("expectedVersion",0.0,"useForMatching",true),true,null).statusCode());
        assertEquals(400,c.send("PUT",POSITION_CONSENT,Map.of("expectedVersion",0,"useForMatching",true,"actorId",c.user),true,null).statusCode());
        positionGrant(c,true);var admin=account("ADMIN");assertFalse(data(admin.send("GET",POSITION_CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void adultOnlyEnableAndVersionConflicts()throws Exception{
        var c=account();positionGrant(c,true);assertEquals(409,c.send("PUT",POSITION_CONSENT,Map.of("expectedVersion",0,"useForMatching",false),true,null).statusCode());
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);
        assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(c.user,new com.competitionpartner.modules.user.dto.SportPositionConsentDtos.Update(1L,true)));
        assertFalse(consentService.save(c.user,new com.competitionpartner.modules.user.dto.SportPositionConsentDtos.Update(1L,false)).useForMatching());
    }
    @Test void concurrentFirstConsentOnlyOneWins()throws Exception{
        var c=account();var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try{var jobs=new ArrayList<Future<Integer>>();for(int i=0;i<2;i++)jobs.add(pool.submit(()->{ready.countDown();go.await();return c.send("PUT",POSITION_CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null).statusCode();}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var codes=new ArrayList<Integer>();for(var j:jobs)codes.add(j.get(30,TimeUnit.SECONDS));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
        assertEquals(1,data(c.send("GET",POSITION_CONSENT,null,false,null)).get("version").asLong());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_sport_position_matching_consents WHERE user_id=?",Integer.class,c.user));
    }
    @Test void staleRecruitmentNeverReadsPrivatePositions()throws Exception{
        var s=scenario("SELECTED",true);projectReady(s);positionGrant(s.viewer,true);positionProfile(s,"ANY");clearInvocations(positions);
        assertEquals(404,s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=4",null,false,null).statusCode());verify(positions,never()).find(anyLong(),anyLong());
    }
    @Test void databaseConstraintsAndVersionOverflow()throws Exception{
        var c=account();positionGrant(c,true);
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE user_sport_position_matching_consents SET version=0 WHERE user_id=?",c.user));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE user_sport_position_matching_consents SET use_for_matching=2 WHERE user_id=?",c.user));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO user_sport_position_matching_consents VALUES(9223372036854775807,1,FALSE,UTC_TIMESTAMP(6))"));
        assertEquals(1,data(c.send("GET",POSITION_CONSENT,null,false,null)).get("version").asLong());
        db.update("UPDATE user_sport_position_matching_consents SET version=9223372036854775807 WHERE user_id=?",c.user);
        assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(c.user,new com.competitionpartner.modules.user.dto.SportPositionConsentDtos.Update(Long.MAX_VALUE,false)));
    }
    @Test void openApiKeepsSeparateConsentSchema()throws Exception{
        var r=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,r.statusCode());var spec=json.readTree(r.body());
        assertTrue(spec.get("components").get("schemas").has("SportPositionMatchingConsent"));assertTrue(spec.get("components").get("schemas").has("SportMatchingConsent"));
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
        for(long user:users){db.update("DELETE FROM user_sport_time_matching_consents WHERE user_id=?",user);db.update("DELETE FROM user_availability WHERE user_id=?",user);}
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
        for(long user:users){db.update("DELETE FROM user_sport_position_choices WHERE user_id=?",user);db.update("DELETE FROM user_sport_position_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_position_matching_consents WHERE user_id=?",user);db.update("DELETE FROM user_sport_choices WHERE user_id=?",user);db.update("DELETE FROM user_sport_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_matching_consents WHERE user_id=?",user);}for(long sport:sportIds){db.update("DELETE FROM matching_sport_positions WHERE sport_id=?",sport);db.update("DELETE FROM matching_sports WHERE id=?",sport);}
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}


}
