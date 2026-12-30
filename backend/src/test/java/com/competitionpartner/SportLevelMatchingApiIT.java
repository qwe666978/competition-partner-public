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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.personal-sport-levels.reads-per-minute=1000","app.personal-sport-levels.writes-per-minute=1000","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.personal-sport.reads-per-minute=1000","app.personal-sport.writes-per-minute=1000","app.personal-sport-positions.reads-per-minute=1000","app.personal-sport-positions.writes-per-minute=1000","app.matching-preview.reads-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class SportLevelMatchingApiIT {

    @Autowired com.competitionpartner.modules.matching.service.MatchingPreparationService preparation;
    @Autowired com.competitionpartner.modules.user.service.SportLevelConsentService consentService;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.PersonalSportLevelMapper levels;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.SportLevelConsentMapper consents;
    @MockitoSpyBean com.competitionpartner.modules.matching.mapper.SportLevelScaleMapper scaleFacts;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportTimeMatchingService timeChecks;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportLevelMatchingService levelChecks;
    static final String LEVEL_CONSENT="/me/sport-level-matching-consent",CONSENT="/me/sport-matching-consent";
    record Scenario(Client captain,Client viewer,long team,long submission,long sport,long scale) {}
    long scale(long sport){return scale(sport,20);}
    long scale(long sport,int count){
        long id=insert("INSERT INTO matching_sport_level_scales(sport_id,code,name,level_count,enabled,version,created_at,updated_at) VALUES(?,?,'合成私有量表',?,TRUE,1,?,?)",sport,"S_"+key().replace("-","").toUpperCase(Locale.ROOT),count,Timestamp.from(NOW),Timestamp.from(NOW));
        for(int i=0;i<count;i++)db.update("INSERT INTO matching_sport_scale_levels VALUES(?,?,?,?)",id,i,"L_"+i,"合成私有等级"+i);return id;
    }
    Scenario scenario(String mode,boolean hard)throws Exception{return scenario(mode,hard,20,3,8,5);}
    Scenario scenario(String mode,boolean hard,int count,int minimum,int maximum,Integer target)throws Exception{
        var c=account();long team=prepared(c),s=sport();data(c.send("PUT",path(team),sportBody(2,s),true,key()));long scale=scale(s,count);
        var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",3);b.put("mode",mode);b.put("hardRequired",hard);b.put("scaleId",mode.equals("RANGE")?Long.toString(scale):null);b.put("minimumIndex",mode.equals("RANGE")?minimum:null);b.put("maximumIndex",mode.equals("RANGE")?maximum:null);b.put("targetIndex",mode.equals("RANGE")?target:null);
        data(c.send("PUT","/me/teams/"+team+"/positions/DEV/sport-level-draft",b,true,key()));
        long sub=submitAt(c,team,4).get("id").asLong();approve(account("MODERATOR"),sub);return new Scenario(c,account(),team,sub,s,scale);
    }
    void levelGrant(Client c,boolean use)throws Exception{long v=data(c.send("GET",LEVEL_CONSENT,null,false,null)).get("version").asLong();data(c.send("PUT",LEVEL_CONSENT,Map.of("expectedVersion",v,"useForMatching",use),true,null));}
    void grant(Client c,boolean use)throws Exception{long v=data(c.send("GET",CONSENT,null,false,null)).get("version").asLong();data(c.send("PUT",CONSENT,Map.of("expectedVersion",v,"useForMatching",use),true,null));}
    void profile(Client c,String mode,Long... ids)throws Exception{long v=data(c.send("GET","/me/sport-preference",null,false,null)).get("version").asLong();data(c.send("PUT","/me/sport-preference",Map.of("expectedVersion",v,"mode",mode,"sportIds",Arrays.stream(ids).map(Object::toString).toList()),true,null));}
    void projectReady(Scenario s)throws Exception{profile(s.viewer,"SELECTED",s.sport);grant(s.viewer,true);}
    void levelProfile(Scenario s,Long scale,Integer index)throws Exception{
        String url="/me/sport-level-preferences/"+s.sport;long v=data(s.viewer.send("GET",url,null,false,null)).get("version").asLong();
        var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",v);b.put("mode",scale==null?"UNKNOWN":"SELECTED");b.put("scaleId",scale==null?null:scale.toString());b.put("levelIndex",index);b.put("confirmed",true);data(s.viewer.send("PUT",url,b,true,null));
    }
    JsonNode preview(Scenario s)throws Exception{return data(s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=5",null,false,null));}
    String check(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow().result().hardChecks().stream().filter(h->h.code().equals("SPORT_LEVEL")).findFirst().orElseThrow().state().name();}
    com.competitionpartner.modules.matching.domain.PreparedMatch preparedMatch(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow();}
    BigDecimal levelValue(Scenario s){return preparedMatch(s).result().parts().stream().filter(p->p.feature()==Feature.LEVEL).findFirst().orElseThrow().value();}
    void levelReady(Scenario s,int index)throws Exception{projectReady(s);levelProfile(s,s.scale,index);levelGrant(s.viewer,true);}
    @Test void internalLevelUsesFullScaleWidthButPreviewHasNoLevelOrScore()throws Exception{
        var s=scenario("RANGE",true);levelReady(s,5);assertEquals(0,BigDecimal.ONE.compareTo(levelValue(s)));
        levelProfile(s,s.scale,3);var prepared=preparedMatch(s);var r=prepared.result();
        assertEquals(0,new BigDecimal("0.8947368421052631578947368421052632").compareTo(levelValue(s)));
        assertEquals(0,new BigDecimal("0.20").compareTo(r.coverage()));assertEquals(Group.NEEDS_CONFIRMATION,r.group());assertNull(r.rawScore());assertNull(r.displayScore());assertTrue(r.supportingReasons().isEmpty());assertTrue(prepared.displayable().isEmpty());
        var p=preview(s);assertEquals(7,p.size());assertEquals("NEEDS_CONFIRMATION",p.get("status").asText());
        for(String forbidden:List.of("合成私有","levelIndex","scaleId","targetIndex","coverage","parts","score","0.894736"))assertFalse(p.toString().contains(forbidden),forbidden);
    }
    @Test void twoLevelScaleCanHaveKnownZeroWithoutExclusionOrFloor()throws Exception{
        var s=scenario("RANGE",true,2,0,1,1);levelReady(s,0);var r=preparedMatch(s).result();
        assertEquals(0,levelValue(s).signum());assertFalse(r.missing().contains(Feature.LEVEL));assertEquals(0,new BigDecimal("0.20").compareTo(r.coverage()));assertEquals(Group.NEEDS_CONFIRMATION,r.group());
    }
    @Test void pointIntervalHasOneUsingPositiveFullScaleWidth()throws Exception{
        var s=scenario("RANGE",true,20,5,5,5);levelReady(s,5);assertEquals(0,BigDecimal.ONE.compareTo(levelValue(s)));
    }
    @Test void noTargetKeepsHardPassButDoesNotPerformAnExtraPrivateReadForFeature()throws Exception{
        var s=scenario("RANGE",true,20,3,8,null);levelReady(s,5);clearInvocations(levels);var prepared=preparedMatch(s);
        assertTrue(prepared.result().hardChecks().stream().anyMatch(c->c.code().equals("SPORT_LEVEL") && c.state()==HardState.PASS));
        assertNull(prepared.result().parts().stream().filter(p->p.feature()==Feature.LEVEL).findFirst().orElseThrow().value());verify(levels).find(s.viewer.user,s.sport);
    }
    @Test void explicitAnyIsOneWithoutScaleConsentOrPrivateLevelReads()throws Exception{
        var s=scenario("ANY",false);projectReady(s);clearInvocations(levels,consents,scaleFacts);
        var p=preparedMatch(s);var r=p.result();var part=r.parts().stream().filter(x->x.feature()==Feature.LEVEL).findFirst().orElseThrow();
        assertEquals(BigDecimal.ONE,part.value());assertEquals(0,new BigDecimal("20").compareTo(part.contribution()));
        assertEquals(0,new BigDecimal("0.20").compareTo(r.coverage()));assertFalse(r.missing().contains(Feature.LEVEL));
        assertEquals(Group.NEEDS_CONFIRMATION,r.group());assertNull(r.rawScore());assertNull(r.displayScore());
        assertTrue(r.supportingReasons().isEmpty());assertTrue(p.displayable().isEmpty());verifyNoInteractions(levels,consents,scaleFacts);
        var outward=preview(s);assertEquals(7,outward.size());assertFalse(outward.has("score"));assertFalse(outward.has("parts"));
        assertFalse(outward.get("message").asText().contains("不限水平"));verifyNoInteractions(levels,consents,scaleFacts);
    }
    @Test void anyDoesNotReadExistingPrivateLevelOrReactivateItsConsent()throws Exception{
        var s=scenario("ANY",false);levelReady(s,19);levelGrant(s.viewer,false);
        db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",s.scale);clearInvocations(levels,consents,scaleFacts);
        assertEquals(BigDecimal.ONE,levelValue(s));verifyNoInteractions(levels,consents,scaleFacts);
        assertEquals(19,db.queryForObject("SELECT level_index FROM user_sport_level_preferences WHERE user_id=? AND sport_id=?",Integer.class,s.viewer.user,s.sport));
        assertFalse(data(s.viewer.send("GET",LEVEL_CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void anyLevelCannotBypassProjectConsentOrItsRevocation()throws Exception{
        var s=scenario("ANY",false);profile(s.viewer,"SELECTED",s.sport);clearInvocations(levels,consents,scaleFacts);
        assertNull(levelValue(s));verifyNoInteractions(levels,consents,scaleFacts);grant(s.viewer,true);assertEquals(BigDecimal.ONE,levelValue(s));
        grant(s.viewer,false);clearInvocations(levels,consents,scaleFacts);assertNull(levelValue(s));verifyNoInteractions(levels,consents,scaleFacts);
    }
    @Test void anyLevelWithDisabledSportIsMissingWithoutPrivateOrScaleReads()throws Exception{
        var s=scenario("ANY",false);projectReady(s);db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s.sport);
        clearInvocations(levels,consents,scaleFacts);assertNull(levelValue(s));verifyNoInteractions(levels,consents,scaleFacts);
    }
    @Test void anyLevelIsNotComputedAfterAnotherKnownHardFailure()throws Exception{
        var s=scenario("ANY",false);profile(s.viewer,"NONE");grant(s.viewer,true);clearInvocations(levels,consents,scaleFacts,levelChecks);
        var r=preparedMatch(s).result();assertEquals(Group.EXCLUDED,r.group());assertTrue(r.parts().stream().allMatch(x->x.value()==null));
        verify(levelChecks,never()).feature(anyLong(),anyLong(),anyLong(),any());verifyNoInteractions(levels,consents,scaleFacts);
    }
    @Test void approvedAnyDoesNotReadPrivateRangeDraftOrRequireItsScale()throws Exception{
        var s=scenario("ANY",false);projectReady(s);
        db.update("UPDATE team_position_sport_level_rules SET mode='RANGE',hard_required=TRUE,scale_id=?,minimum_index=3,maximum_index=8,target_index=5 WHERE position_id IN (SELECT id FROM team_positions WHERE team_id=?)",s.scale,s.team);
        clearInvocations(levels,consents,scaleFacts);assertEquals(BigDecimal.ONE,levelValue(s));verifyNoInteractions(levels,consents,scaleFacts);
    }
    @Test void privateAnyCannotOverrideApprovedRangeOrItsConsentRequirement()throws Exception{
        var s=scenario("RANGE",false);projectReady(s);
        db.update("UPDATE team_position_sport_level_rules SET mode='ANY',hard_required=FALSE,scale_id=NULL,minimum_index=NULL,maximum_index=NULL,target_index=NULL WHERE position_id IN (SELECT id FROM team_positions WHERE team_id=?)",s.team);
        clearInvocations(levels);assertNull(levelValue(s));verifyNoInteractions(levels);
        levelProfile(s,s.scale,2);levelGrant(s.viewer,true);assertEquals(0,levelValue(s).signum());
    }
    @Test void unknownLevelRequirementStillDoesNotProduceAConstantOrReadPrivateData()throws Exception{
        var s=scenario("UNKNOWN",false);projectReady(s);clearInvocations(levels,consents,scaleFacts);
        assertNull(levelValue(s));verifyNoInteractions(levels,consents,scaleFacts);
    }
    @Test void optionalRangeUsesSameFullScaleFormulaAndClosedBounds()throws Exception{
        var s=scenario("RANGE",false);levelReady(s,5);assertEquals(0,BigDecimal.ONE.compareTo(levelValue(s)));
        levelProfile(s,s.scale,3);assertEquals(0,new BigDecimal("0.8947368421052631578947368421052632").compareTo(levelValue(s)));
        levelProfile(s,s.scale,8);assertEquals(0,new BigDecimal("0.8421052631578947368421052631578947").compareTo(levelValue(s)));
    }
    @Test void optionalOutsideRangeIsKnownZeroAndNeverAnExclusionOrOutwardScore()throws Exception{
        var s=scenario("RANGE",false);levelReady(s,2);
        for(int index:new int[]{2,9}){
            levelProfile(s,s.scale,index);var p=preparedMatch(s);var r=p.result();assertEquals(Group.NEEDS_CONFIRMATION,r.group());
            var part=r.parts().stream().filter(x->x.feature()==Feature.LEVEL).findFirst().orElseThrow();
            assertEquals(0,part.value().signum());assertEquals(0,part.contribution().signum());assertFalse(r.missing().contains(Feature.LEVEL));
            assertEquals(0,new BigDecimal("0.20").compareTo(r.coverage()));assertNull(r.rawScore());assertNull(r.displayScore());
            assertTrue(r.supportingReasons().isEmpty());assertTrue(p.displayable().isEmpty());
            assertTrue(r.hardChecks().stream().anyMatch(x->x.code().equals("SPORT_LEVEL") && x.state()==HardState.UNKNOWN));
        }
        var outward=preview(s);assertEquals(7,outward.size());assertEquals("NEEDS_CONFIRMATION",outward.get("status").asText());
        for(String secret:List.of("合成私有","levelIndex","scaleId","targetIndex","score","coverage","parts"))assertFalse(outward.toString().contains(secret),secret);
    }
    @Test void optionalRangeNeedsIndependentConsentAndRevocationKeepsPrivateFilling()throws Exception{
        var s=scenario("RANGE",false);projectReady(s);levelProfile(s,s.scale,5);clearInvocations(levels);
        assertNull(levelValue(s));verifyNoInteractions(levels);levelGrant(s.viewer,true);assertEquals(0,BigDecimal.ONE.compareTo(levelValue(s)));
        levelGrant(s.viewer,false);clearInvocations(levels);assertNull(levelValue(s));verifyNoInteractions(levels);
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_sport_level_preferences WHERE user_id=?",Integer.class,s.viewer.user));
        assertTrue(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void optionalRangeWithoutTargetDoesNotReadPrivateLevelsOrConsent()throws Exception{
        var s=scenario("RANGE",false,20,3,8,null);levelReady(s,5);clearInvocations(levels,consents);
        assertNull(levelValue(s));verifyNoInteractions(levels,consents);
    }
    @Test void optionalRangeCannotConvertScaleOrScoreDisabledScaleAsZero()throws Exception{
        var s=scenario("RANGE",false);levelReady(s,19);db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",s.scale);clearInvocations(levels);
        assertNull(levelValue(s));verifyNoInteractions(levels);
        long newer=scale(s.sport);levelProfile(s,newer,19);db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",newer);
        db.update("UPDATE matching_sport_level_scales SET enabled=TRUE WHERE id=?",s.scale);assertNull(levelValue(s));
    }
    @Test void optionalRangeUsesFrozenTargetAndOnlyOwnSameSportLevel()throws Exception{
        var s=scenario("RANGE",false);levelReady(s,3);
        db.update("UPDATE team_position_sport_level_rules SET target_index=3 WHERE position_id IN (SELECT id FROM team_positions WHERE team_id=?)",s.team);
        clearInvocations(levels);assertEquals(0,new BigDecimal("0.8947368421052631578947368421052632").compareTo(levelValue(s)));
        verify(levels).find(s.viewer.user,s.sport);verify(levels,never()).find(eq(s.captain.user),anyLong());
        verify(levels,never()).find(eq(s.viewer.user),longThat(id->id!=s.sport));
    }
    @Test void optionalRangeIsNotReadWhenAnotherHardConditionFails()throws Exception{
        var s=scenario("RANGE",false);levelReady(s,5);profile(s.viewer,"NONE");clearInvocations(levels,levelChecks);
        var r=preparedMatch(s).result();assertEquals(Group.EXCLUDED,r.group());assertTrue(r.parts().stream().allMatch(x->x.value()==null));
        verifyNoInteractions(levels);verify(levelChecks,never()).feature(anyLong(),anyLong(),anyLong(),any());
    }
    @Test void optionalRangeCannotReplaceProjectConsent()throws Exception{
        var s=scenario("RANGE",false);profile(s.viewer,"SELECTED",s.sport);levelProfile(s,s.scale,5);levelGrant(s.viewer,true);clearInvocations(levels);
        assertNull(levelValue(s));verifyNoInteractions(levels);grant(s.viewer,true);assertNotNull(levelValue(s));
        grant(s.viewer,false);clearInvocations(levels);assertNull(levelValue(s));verifyNoInteractions(levels);
    }
    @Test void optionalRangeSnapshotCompletesButNextRequestSeesConcurrentRevocation()throws Exception{
        var s=scenario("RANGE",false);levelReady(s,3);var reached=new CountDownLatch(1);var resume=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(call->{var result=call.callRealMethod();reached.countDown();assertTrue(resume.await(15,TimeUnit.SECONDS));return result;})
            .when(timeChecks).check(eq(s.viewer.user),eq(s.submission),anyLong(),any(),any(),any(),any());
        try{
            var first=pool.submit(()->levelValue(s));assertTrue(reached.await(15,TimeUnit.SECONDS));levelGrant(s.viewer,false);resume.countDown();
            assertEquals(0,new BigDecimal("0.8947368421052631578947368421052632").compareTo(first.get(20,TimeUnit.SECONDS)));
            doCallRealMethod().when(timeChecks).check(anyLong(),anyLong(),anyLong(),any(),any(),any(),any());clearInvocations(levels);
            assertNull(levelValue(s));verifyNoInteractions(levels);
        }finally{resume.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void revokeRemovesFeatureOnNextReadAndPreservesFillingAndProjectGrant()throws Exception{
        var s=scenario("RANGE",true);levelReady(s,3);assertNotNull(levelValue(s));levelGrant(s.viewer,false);clearInvocations(levels);
        assertNull(levelValue(s));verifyNoInteractions(levels);assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_sport_level_preferences WHERE user_id=?",Integer.class,s.viewer.user));
        assertTrue(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void disabledOrDifferentScaleNeverConvertsPrivateLevelForFeature()throws Exception{
        var s=scenario("RANGE",true);levelReady(s,5);db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",s.scale);clearInvocations(levels);
        assertNull(levelValue(s));verifyNoInteractions(levels);
        long newer=scale(s.sport);levelProfile(s,newer,5);db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",newer);db.update("UPDATE matching_sport_level_scales SET enabled=TRUE WHERE id=?",s.scale);
        assertNull(levelValue(s));assertEquals(Long.toString(newer),data(s.viewer.send("GET","/me/sport-level-preferences/"+s.sport,null,false,null)).at("/selection/scaleId").asText());
    }
    @Test void featureUsesFrozenTargetAndOnlyTheActorsSameSportLevel()throws Exception{
        var s=scenario("RANGE",true);levelReady(s,3);db.update("DELETE FROM team_position_sport_level_rules WHERE position_id IN (SELECT id FROM team_positions WHERE team_id=?)",s.team);clearInvocations(levels);
        assertEquals(0,new BigDecimal("0.8947368421052631578947368421052632").compareTo(levelValue(s)));
        verify(levels,times(2)).find(s.viewer.user,s.sport);verify(levels,never()).find(eq(s.captain.user),anyLong());verify(levels,never()).find(eq(s.viewer.user),longThat(id->id!=s.sport));
    }
    @Test void outsideMandatoryRangeNeverCallsLevelFeature()throws Exception{
        var s=scenario("RANGE",true);levelReady(s,19);clearInvocations(levelChecks);var r=preparedMatch(s).result();
        assertEquals(Group.EXCLUDED,r.group());assertTrue(r.parts().stream().allMatch(p->p.value()==null));verify(levelChecks,never()).feature(anyLong(),anyLong(),anyLong(),any());
    }
    @Test void laterTimeFailureSkipsLevelFeatureEvenWhenItsHardRangePassed()throws Exception{
        var s=scenario("RANGE",true);levelReady(s,5);
        // Extra synthetic frozen declarations isolate the hard gate, not human approval.
        db.update("INSERT INTO team_submission_position_time_rules(submission_id,position_id,sync_mode,weekly_hours,hard_minimum) SELECT ?,id,'REQUIRED',2,TRUE FROM team_positions WHERE team_id=? AND code='DEV' ON DUPLICATE KEY UPDATE sync_mode='REQUIRED',weekly_hours=2,hard_minimum=TRUE",s.submission,s.team);
        db.update("INSERT INTO team_submission_schedules(submission_id,team_id,time_zone) VALUES(?,?,'Etc/UTC')",s.submission,s.team);
        db.update("INSERT INTO team_submission_schedule_slots(submission_id,slot_number,weekday,start_minute,end_minute) VALUES(?,0,3,600,720)",s.submission);
        db.update("UPDATE user_match_preferences SET time_zone='Etc/UTC' WHERE user_id=?",s.viewer.user);
        db.update("INSERT INTO user_availability(user_id,weekday,start_minute,end_minute) VALUES(?,3,800,900)",s.viewer.user);
        db.update("INSERT INTO user_sport_time_matching_consents VALUES(?,1,TRUE,?)",s.viewer.user,Timestamp.from(NOW));
        clearInvocations(levelChecks);var r=preparedMatch(s).result();assertEquals(Group.EXCLUDED,r.group());
        assertTrue(r.hardChecks().stream().anyMatch(c->c.code().equals("SPORT_TIME") && c.state()==HardState.FAIL));verify(levelChecks,never()).feature(anyLong(),anyLong(),anyLong(),any());
    }
    @Test void featureRequiresAnEstablishedTransaction()throws Exception{
        clearInvocations(levels);assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->levelChecks.feature(1,2,3,HardState.PASS));verifyNoInteractions(levels);
    }
    @Test void inFlightSnapshotMayCompleteButNextRequestSeesConcurrentRevocation()throws Exception{
        var s=scenario("RANGE",true);levelReady(s,3);var reached=new CountDownLatch(1);var resume=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(call->{var result=call.callRealMethod();reached.countDown();assertTrue(resume.await(15,TimeUnit.SECONDS));return result;})
            .when(timeChecks).check(eq(s.viewer.user),eq(s.submission),anyLong(),any(),any(),any(),any());
        try{
            var first=pool.submit(()->levelValue(s));assertTrue(reached.await(15,TimeUnit.SECONDS));levelGrant(s.viewer,false);resume.countDown();assertEquals(0,new BigDecimal("0.8947368421052631578947368421052632").compareTo(first.get(20,TimeUnit.SECONDS)));
            doCallRealMethod().when(timeChecks).check(anyLong(),anyLong(),anyLong(),any(),any(),any(),any());clearInvocations(levels);assertNull(levelValue(s));verifyNoInteractions(levels);
        }finally{resume.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void withoutIndependentGrantNoPrivateLevelRead()throws Exception{
        var s=scenario("RANGE",true);projectReady(s);levelProfile(s,s.scale,5);clearInvocations(levels);assertEquals("UNKNOWN",check(s));var r=preview(s);assertEquals(7,r.size());assertEquals("NEEDS_CONFIRMATION",r.get("status").asText());verify(levels,never()).find(anyLong(),anyLong());assertFalse(r.toString().contains("合成私有"));assertFalse(r.has("score"));
    }
    @Test void levelGrantCannotReplaceProjectGrant()throws Exception{
        var s=scenario("RANGE",true);profile(s.viewer,"SELECTED",s.sport);levelProfile(s,s.scale,5);levelGrant(s.viewer,true);clearInvocations(levels);assertEquals("UNKNOWN",check(s));verify(levels,never()).find(anyLong(),anyLong());assertFalse(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void anyNeverReadsConsentOrPrivateLevel()throws Exception{
        var s=scenario("ANY",false);clearInvocations(levels,consents);assertEquals("PASS",check(s));assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());verify(levels,never()).find(anyLong(),anyLong());verify(consents,never()).permitted(anyLong());
    }
    @Test void optionalHardPhaseDoesNotReadLevelAndAbsentSnapshotCannotScore()throws Exception{
        var s=scenario("RANGE",false);levelReady(s,19);clearInvocations(levels);
        long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,s.team);
        assertEquals(HardState.UNKNOWN,levelChecks.check(s.viewer.user,s.submission,position,HardState.PASS).state());verifyNoInteractions(levels);
        assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());verifyNoInteractions(levels);
        assertEquals(0,levelValue(s).signum());verify(levels).find(s.viewer.user,s.sport);
        db.update("DELETE FROM team_submission_position_sport_levels WHERE submission_id=?",s.submission);clearInvocations(levels);
        assertNull(levelValue(s));verifyNoInteractions(levels);
    }
    @Test void closedBoundsAndOutsideAreReflectedOnlyAsGenericSelfReasons()throws Exception{
        var s=scenario("RANGE",true);projectReady(s);levelGrant(s.viewer,true);assertEquals("UNKNOWN",check(s));
        for(int i:new int[]{0,2,3,5,8,9,19}){levelProfile(s,s.scale,i);assertEquals(i>=3 && i<=8?"PASS":"FAIL",check(s));var r=preview(s);assertEquals(7,r.size());assertEquals(i>=3 && i<=8?"NEEDS_CONFIRMATION":"EXCLUDED",r.get("status").asText());assertFalse(r.toString().contains("合成私有"));assertFalse(r.has("hardChecks"));if(i<3 || i>8)assertTrue(r.get("message").asText().contains("运动水平条件不满足"));}
    }
    @Test void failedLevelStopsTimeChecksAndOnlyReturnsGenericSelfExplanation()throws Exception{
        var s=scenario("RANGE",true);projectReady(s);levelGrant(s.viewer,true);levelProfile(s,s.scale,19);
        clearInvocations(timeChecks);var p=preview(s);
        assertEquals("EXCLUDED",p.get("status").asText());assertEquals(7,p.size());assertTrue(p.get("message").asText().contains("运动水平条件不满足"));
        verifyNoInteractions(timeChecks);assertFalse(p.toString().contains("合成私有"));
    }
    @Test void disabledScaleAndNewVersionDoNotConvertPrivateLevel()throws Exception{
        var s=scenario("RANGE",true);projectReady(s);levelProfile(s,s.scale,5);levelGrant(s.viewer,true);assertEquals("PASS",check(s));db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",s.scale);clearInvocations(levels);assertEquals("UNKNOWN",check(s));verify(levels,never()).find(anyLong(),anyLong());
        long newer=scale(s.sport);levelProfile(s,newer,5);db.update("UPDATE matching_sport_level_scales SET enabled=FALSE WHERE id=?",newer);db.update("UPDATE matching_sport_level_scales SET enabled=TRUE WHERE id=?",s.scale);assertEquals("UNKNOWN",check(s));assertEquals(Long.toString(newer),data(s.viewer.send("GET","/me/sport-level-preferences/"+s.sport,null,false,null)).at("/selection/scaleId").asText());
    }
    @Test void revokeImmediatelyStopsSubsequentPrivateReadsAndPreservesFilling()throws Exception{
        var s=scenario("RANGE",true);projectReady(s);levelProfile(s,s.scale,5);levelGrant(s.viewer,true);assertEquals("PASS",check(s));levelGrant(s.viewer,false);clearInvocations(levels);assertEquals("UNKNOWN",check(s));verify(levels,never()).find(anyLong(),anyLong());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_sport_level_preferences WHERE user_id=?",Integer.class,s.viewer.user));assertTrue(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void disabledSportIsUnknownWithoutProfileRead()throws Exception{
        var s=scenario("RANGE",true);projectReady(s);levelProfile(s,s.scale,5);levelGrant(s.viewer,true);db.update("UPDATE matching_sports SET enabled=FALSE WHERE id=?",s.sport);clearInvocations(levels);assertEquals("UNKNOWN",check(s));verify(levels,never()).find(anyLong(),anyLong());
    }
    @Test void strictSelfOnlyConsentAndCsrf()throws Exception{
        var c=account();var initial=data(c.send("GET",LEVEL_CONSENT,null,false,null));assertEquals(0,initial.get("version").asLong());assertFalse(initial.get("useForMatching").asBoolean());assertEquals(2,initial.size());
        assertEquals(401,new Client().send("GET",LEVEL_CONSENT,null,false,null).statusCode());assertEquals(400,c.send("GET",LEVEL_CONSENT+"?userId="+c.user,null,false,null).statusCode());assertEquals(403,c.send("PUT",LEVEL_CONSENT,Map.of("expectedVersion",0,"useForMatching",true),false,null).statusCode());
        for(Object use:List.of("true",1))assertEquals(400,c.send("PUT",LEVEL_CONSENT,Map.of("expectedVersion",0,"useForMatching",use),true,null).statusCode());
        assertEquals(400,c.send("PUT",LEVEL_CONSENT,Map.of("expectedVersion",0.0,"useForMatching",true),true,null).statusCode());assertEquals(400,c.send("PUT",LEVEL_CONSENT,Map.of("expectedVersion",0,"useForMatching",true,"actorId",c.user),true,null).statusCode());
        levelGrant(c,true);var admin=account("ADMIN");assertFalse(data(admin.send("GET",LEVEL_CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void onlyAdultCanEnableButTeenCanRevoke()throws Exception{
        var c=account();levelGrant(c,true);assertEquals(409,c.send("PUT",LEVEL_CONSENT,Map.of("expectedVersion",0,"useForMatching",false),true,null).statusCode());db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);assertEquals(0,consents.permitted(c.user));
        assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(c.user,new com.competitionpartner.modules.user.dto.SportLevelConsentDtos.Update(1L,true)));assertFalse(consentService.save(c.user,new com.competitionpartner.modules.user.dto.SportLevelConsentDtos.Update(1L,false)).useForMatching());
    }
    @Test void concurrentFirstGrantOnlyOneVersionWins()throws Exception{
        var c=account();var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try{var jobs=new ArrayList<Future<Integer>>();for(int i=0;i<2;i++)jobs.add(pool.submit(()->{ready.countDown();go.await();return c.send("PUT",LEVEL_CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null).statusCode();}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var codes=new ArrayList<Integer>();for(var j:jobs)codes.add(j.get(30,TimeUnit.SECONDS));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
        assertEquals(1,data(c.send("GET",LEVEL_CONSENT,null,false,null)).get("version").asLong());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_sport_level_matching_consents WHERE user_id=?",Integer.class,c.user));
    }
    @Test void staleRecruitmentCannotTriggerPrivateRead()throws Exception{
        var s=scenario("RANGE",true);projectReady(s);levelProfile(s,s.scale,5);levelGrant(s.viewer,true);clearInvocations(levels);assertEquals(404,s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=4",null,false,null).statusCode());verify(levels,never()).find(anyLong(),anyLong());
    }
    @Test void adultOrAccountStatusLossStopsPermittedUse()throws Exception{
        var c=account();levelGrant(c,true);assertEquals(1,consents.permitted(c.user));db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(0,consents.permitted(c.user));assertEquals(401,c.send("GET",LEVEL_CONSENT,null,false,null).statusCode());
    }
    @Test void sqlConstraintsAndExhaustedVersionRejectChanges()throws Exception{
        var c=account();levelGrant(c,true);assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE user_sport_level_matching_consents SET version=0 WHERE user_id=?",c.user));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE user_sport_level_matching_consents SET use_for_matching=2 WHERE user_id=?",c.user));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO user_sport_level_matching_consents VALUES(9223372036854775807,1,FALSE,UTC_TIMESTAMP(6))"));db.update("UPDATE user_sport_level_matching_consents SET version=9223372036854775807 WHERE user_id=?",c.user);assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(c.user,new com.competitionpartner.modules.user.dto.SportLevelConsentDtos.Update(Long.MAX_VALUE,false)));
    }
    @Test void openApiKeepsIndependentConsentSchema()throws Exception{
        var r=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,r.statusCode());var spec=json.readTree(r.body());assertTrue(spec.at("/components/schemas").has("SportLevelMatchingConsent"));assertTrue(spec.at("/components/schemas").has("SportPositionMatchingConsent"));
    }
    @Test void incompleteEnabledScaleAfterApprovalIsUnknownWithoutPrivateRead()throws Exception{
        var s=scenario("RANGE",true);projectReady(s);levelProfile(s,s.scale,5);levelGrant(s.viewer,true);db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id=? AND level_index=19",s.scale);clearInvocations(levels);assertEquals("UNKNOWN",check(s));verify(levels,never()).find(anyLong(),anyLong());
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
        for(long user:users){db.update("DELETE FROM user_sport_level_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_level_matching_consents WHERE user_id=?",user);db.update("DELETE FROM user_sport_position_choices WHERE user_id=?",user);db.update("DELETE FROM user_sport_position_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_position_matching_consents WHERE user_id=?",user);db.update("DELETE FROM user_sport_choices WHERE user_id=?",user);db.update("DELETE FROM user_sport_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_matching_consents WHERE user_id=?",user);}for(long sport:sportIds){db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id IN (SELECT id FROM matching_sport_level_scales WHERE sport_id=?)",sport);db.update("DELETE FROM matching_sport_level_scales WHERE sport_id=?",sport);db.update("DELETE FROM matching_sport_positions WHERE sport_id=?",sport);db.update("DELETE FROM matching_sports WHERE id=?",sport);}
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}


}
