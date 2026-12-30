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
class SportTimeMatchingApiIT {


    @Autowired com.competitionpartner.modules.matching.service.MatchingPreparationService preparation;
    @Autowired com.competitionpartner.modules.user.service.SportTimeConsentService consentService;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.SportTimeProfileMapper profiles;
    @MockitoSpyBean com.competitionpartner.modules.user.mapper.SportTimeConsentMapper consents;
    @MockitoSpyBean com.competitionpartner.modules.matching.service.SportTimeMatchingService timeChecks;
    static final String TIME_CONSENT="/me/sport-time-matching-consent",CONSENT="/me/sport-matching-consent";
    record Scenario(Client captain,Client viewer,long team,long submission,long sport) {}
    Scenario scenario(String mode,boolean hard)throws Exception{return scenario(mode,hard,2);}
    Scenario scenario(String mode,boolean hard,Integer hours)throws Exception{
        var c=account();long team=prepared(c),sport=sport();data(c.send("PUT",path(team),sportBody(2,sport),true,key()));
        data(c.send("PUT","/me/teams/"+team+"/schedule-draft",Map.of("expectedVersion",3,"timeZone","Etc/UTC","availability",List.of(Map.of("weekday",3,"startMinute",600,"endMinute",720))),true,key()));
        var rule=new LinkedHashMap<String,Object>();rule.put("syncMode",mode);rule.put("hardMinimum",hard);rule.put("weeklyHours",mode.equals("REQUIRED")?hours:null);
        data(c.send("PUT","/me/teams/"+team+"/position-time-draft",Map.of("expectedVersion",4,"positions",List.of(Map.of("positionCode","DEV","timeRequirement",rule))),true,key()));
        long sub=submitAt(c,team,5).get("id").asLong();approve(account("MODERATOR"),sub);return new Scenario(c,account(),team,sub,sport);
    }
    void timeGrant(Client c,boolean use)throws Exception{long v=data(c.send("GET",TIME_CONSENT,null,false,null)).get("version").asLong();data(c.send("PUT",TIME_CONSENT,Map.of("expectedVersion",v,"useForMatching",use),true,null));}
    void projectReady(Scenario s)throws Exception{data(s.viewer.send("PUT","/me/sport-preference",Map.of("expectedVersion",0,"mode","SELECTED","sportIds",List.of(Long.toString(s.sport))),true,null));data(s.viewer.send("PUT",CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null));}
    void personal(Scenario s,String zone,int from,int to){db.update("UPDATE user_match_preferences SET time_zone=? WHERE user_id=?",zone,s.viewer.user);db.update("DELETE FROM user_availability WHERE user_id=?",s.viewer.user);db.update("INSERT INTO user_availability(user_id,weekday,start_minute,end_minute) VALUES(?,3,?,?)",s.viewer.user,from,to);}
    JsonNode preview(Scenario s)throws Exception{return data(s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=6",null,false,null));}
    String check(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow().result().hardChecks().stream().filter(h->h.code().equals("SPORT_TIME")).findFirst().orElseThrow().state().name();}
    com.competitionpartner.modules.matching.domain.PreparedMatch preparedMatch(Scenario s){return preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").orElseThrow();}
    BigDecimal timeValue(Scenario s){return preparedMatch(s).result().parts().stream().filter(p->p.feature()==Feature.TIME).findFirst().orElseThrow().value();}
    void readyTime(Scenario s,int from,int to)throws Exception{projectReady(s);personal(s,"Etc/UTC",from,to);timeGrant(s.viewer,true);}
    @Test void internalSoftTimeIsKnownZeroPartialOrOneWithoutOutwardHoursOrScore()throws Exception{
        var s=scenario("REQUIRED",false);readyTime(s,780,840);var prepared=preparedMatch(s);var r=prepared.result();
        assertEquals(0,timeValue(s).signum());assertEquals(0,new BigDecimal("0.30").compareTo(r.coverage()));assertFalse(r.missing().contains(Feature.TIME));
        assertEquals(Group.NEEDS_CONFIRMATION,r.group());assertNull(r.rawScore());assertNull(r.displayScore());assertTrue(r.supportingReasons().isEmpty());assertTrue(prepared.displayable().isEmpty());assertNull(prepared.time());
        personal(s,"Etc/UTC",660,720);assertEquals(0,new BigDecimal("0.5").compareTo(timeValue(s)));personal(s,"Etc/UTC",600,720);assertEquals(0,BigDecimal.ONE.compareTo(timeValue(s)));
        var p=preview(s);assertEquals(7,p.size());assertEquals("NEEDS_CONFIRMATION",p.get("status").asText());
        for(String forbidden:List.of("Etc/UTC","weeklyOverlapHours","overlapHours","timeZone","coverage","parts","score","startMinute"))assertFalse(p.toString().contains(forbidden),forbidden);
    }
    @Test void hardTimeFailureIsExcludedWithoutCallingTheSoftFeature()throws Exception{
        var s=scenario("REQUIRED",true);readyTime(s,660,720);clearInvocations(timeChecks);var r=preparedMatch(s).result();
        assertEquals(Group.EXCLUDED,r.group());assertTrue(r.parts().stream().allMatch(p->p.value()==null));
        verify(timeChecks,never()).feature(anyLong(),anyLong(),anyLong(),any(),any(),any(),any());
    }
    @Test void defaultOffSoftTimeNeverReadsPersonalTime()throws Exception{
        var s=scenario("REQUIRED",false);projectReady(s);personal(s,"Etc/UTC",600,720);clearInvocations(profiles);
        assertNull(timeValue(s));verifyNoInteractions(profiles);
    }
    @Test void emptyTimeIsMissingRatherThanAnInventedZeroFeature()throws Exception{
        var s=scenario("REQUIRED",false);projectReady(s);timeGrant(s.viewer,true);assertNull(timeValue(s));
    }
    @Test void noSyncDoesNotInferAsyncOneEvenWhenGrantedAndDataExists()throws Exception{
        var s=scenario("NOT_REQUIRED",false);readyTime(s,600,720);clearInvocations(profiles,consents);
        assertNull(timeValue(s));verifyNoInteractions(profiles,consents);assertEquals("PASS",check(s));
    }
    @Test void requiredWithoutWeeklyHoursIsMissingWithoutPersonalReads()throws Exception{
        var s=scenario("REQUIRED",false,null);readyTime(s,600,720);clearInvocations(profiles,consents);
        assertNull(timeValue(s));verifyNoInteractions(profiles,consents);
    }
    @Test void revokeMakesSoftTimeMissingButKeepsPrivateScheduleAndOtherGrant()throws Exception{
        var s=scenario("REQUIRED",false);readyTime(s,660,720);assertNotNull(timeValue(s));timeGrant(s.viewer,false);clearInvocations(profiles);
        assertNull(timeValue(s));verifyNoInteractions(profiles);assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_availability WHERE user_id=?",Integer.class,s.viewer.user));
        assertTrue(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void featureUsesFrozenScheduleAndOnlyCurrentActorsMinimalTimeFacts()throws Exception{
        var s=scenario("REQUIRED",false);readyTime(s,660,720);db.update("UPDATE team_schedule_draft_slots SET start_minute=800,end_minute=900 WHERE team_id=?",s.team);clearInvocations(profiles);
        assertEquals(0,new BigDecimal("0.5").compareTo(timeValue(s)));verify(profiles).zone(s.viewer.user);verify(profiles).slots(s.viewer.user);
        verify(profiles,never()).zone(s.captain.user);verify(profiles,never()).slots(s.captain.user);
    }
    @Test void validityDoesNotShortenDenominatorButOfficialDeadlineDoes()throws Exception{
        var s=scenario("REQUIRED",false);readyTime(s,600,720);db.update("UPDATE user_availability SET valid_from='2026-11-11',valid_to='2026-11-11' WHERE user_id=?",s.viewer.user);
        assertEquals(0,new BigDecimal("0.25").compareTo(timeValue(s)));
        var close=Timestamp.from(NOW.plusSeconds(7*86400));
        // Keep the synthetic public recruitment valid: recruitment must not outlast registration.
        db.update("UPDATE competition_revisions SET registration_closes_at=? WHERE id=?",close,revision);
        clearInvocations(profiles);
        assertTrue(preparation.prepare(s.viewer.user,s.team,s.submission,"DEV").isEmpty());
        verifyNoInteractions(profiles);
        db.update("UPDATE team_recruitment_submissions SET recruitment_deadline=? WHERE id=?",close,s.submission);
        assertEquals(0,BigDecimal.ONE.compareTo(timeValue(s)));
    }
    @Test void invalidStoredZoneProducesMissingFeatureRatherThanZero()throws Exception{
        var s=scenario("REQUIRED",false);readyTime(s,600,720);personal(s,"bad-zone",600,720);assertNull(timeValue(s));
    }
    @Test void featureRequiresTheEstablishedTransaction()throws Exception{
        clearInvocations(profiles);
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->timeChecks.feature(1,2,3,HardState.PASS,NOW,NOW.plusSeconds(86400),NOW.plusSeconds(86400)));verifyNoInteractions(profiles);
    }
    @Test void concurrentRevocationPreservesInFlightSnapshotButStopsNextRequestReads()throws Exception{
        var s=scenario("REQUIRED",false);readyTime(s,660,720);var reached=new CountDownLatch(1);var resume=new CountDownLatch(1);var pool=Executors.newSingleThreadExecutor();
        doAnswer(call->{var result=call.callRealMethod();reached.countDown();assertTrue(resume.await(15,TimeUnit.SECONDS));return result;})
            .when(timeChecks).check(eq(s.viewer.user),eq(s.submission),anyLong(),any(),any(),any(),any());
        try{
            var first=pool.submit(()->timeValue(s));assertTrue(reached.await(15,TimeUnit.SECONDS));timeGrant(s.viewer,false);resume.countDown();assertEquals(0,new BigDecimal("0.5").compareTo(first.get(20,TimeUnit.SECONDS)));
            doCallRealMethod().when(timeChecks).check(anyLong(),anyLong(),anyLong(),any(),any(),any(),any());clearInvocations(profiles);assertNull(timeValue(s));verifyNoInteractions(profiles);
        }finally{resume.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void defaultGrantOffNeverReadsTime()throws Exception{var s=scenario("REQUIRED",true);projectReady(s);personal(s,"Etc/UTC",600,720);clearInvocations(profiles);assertEquals("UNKNOWN",check(s));assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());verifyNoInteractions(profiles);}
    @Test void noSyncAndSoftRequirementNeverReadPrivateTime()throws Exception{var s=scenario("NOT_REQUIRED",false);clearInvocations(profiles,consents);assertEquals("PASS",check(s));verifyNoInteractions(profiles,consents);}
    @Test void nonHardRequirementHardCheckStillDoesNotRead()throws Exception{var s=scenario("REQUIRED",false);projectReady(s);timeGrant(s.viewer,true);clearInvocations(profiles,consents);long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,s.team);assertEquals(HardState.UNKNOWN,timeChecks.check(s.viewer.user,s.submission,position,HardState.PASS,NOW,NOW.plusSeconds(28*86400),NOW.plusSeconds(35*86400)).state());verifyNoInteractions(profiles,consents);}
    @Test void missingAndOldRuleStayUnknown()throws Exception{var s=scenario("UNKNOWN",false);clearInvocations(profiles);assertEquals("UNKNOWN",check(s));verifyNoInteractions(profiles);db.update("DELETE FROM team_submission_position_time_rules WHERE submission_id=?",s.submission);assertEquals("UNKNOWN",check(s));}
    @Test void independentPermissionCannotReplaceProjectGrant()throws Exception{var s=scenario("REQUIRED",true);timeGrant(s.viewer,true);personal(s,"Etc/UTC",600,720);clearInvocations(profiles);assertEquals("UNKNOWN",check(s));verifyNoInteractions(profiles);assertFalse(data(s.viewer.send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());}
    @Test void exactBoundaryPassUnderMinimumFailsAndProjectionIsMinimal()throws Exception{
        var s=scenario("REQUIRED",true);projectReady(s);timeGrant(s.viewer,true);personal(s,"Etc/UTC",600,720);assertEquals("PASS",check(s));assertEquals("NEEDS_CONFIRMATION",preview(s).get("status").asText());
        personal(s,"Etc/UTC",600,705);var r=preview(s);assertEquals("FAIL",check(s));assertEquals("EXCLUDED",r.get("status").asText());assertEquals(7,r.size());assertTrue(r.get("message").asText().contains("体育共同时间未达到岗位硬下限"));for(String forbidden:List.of("Etc/UTC","weeklyOverlapHours","overlapHours","timeZone","hardChecks","score"))assertFalse(r.toString().contains(forbidden));
    }
    @Test void emptyPersonalTimeIsUnknownNotZero()throws Exception{var s=scenario("REQUIRED",true);projectReady(s);timeGrant(s.viewer,true);assertEquals("UNKNOWN",check(s));}
    @Test void revokePreservesPrivateFillingAndStopsFutureReads()throws Exception{var s=scenario("REQUIRED",true);projectReady(s);personal(s,"Etc/UTC",600,720);timeGrant(s.viewer,true);assertEquals("PASS",check(s));timeGrant(s.viewer,false);clearInvocations(profiles);assertEquals("UNKNOWN",check(s));verifyNoInteractions(profiles);assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_availability WHERE user_id=?",Integer.class,s.viewer.user));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_sport_level_matching_consents WHERE user_id=?",Integer.class,s.viewer.user));}
    @Test void comparesFrozenDeclarationAndNeverReadsCaptainTime()throws Exception{var s=scenario("REQUIRED",true);projectReady(s);personal(s,"Etc/UTC",600,720);timeGrant(s.viewer,true);db.update("UPDATE team_schedule_draft_slots SET start_minute=800,end_minute=900 WHERE team_id=?",s.team);clearInvocations(profiles);assertEquals("PASS",check(s));verify(profiles,times(2)).zone(s.viewer.user);verify(profiles,times(2)).slots(s.viewer.user);verify(profiles,never()).zone(s.captain.user);}
    @Test void actualTimezoneAndValidityRulesAreReused()throws Exception{var s=scenario("REQUIRED",true);projectReady(s);timeGrant(s.viewer,true);personal(s,"America/New_York",300,420);assertEquals("PASS",check(s));db.update("UPDATE user_availability SET valid_from='2026-11-11',valid_to='2026-11-11' WHERE user_id=?",s.viewer.user);assertEquals("FAIL",check(s));}
    @Test void staleRecruitmentAndMissingTeamSlotsDoNotReadPrivateTime()throws Exception{var s=scenario("REQUIRED",true);projectReady(s);timeGrant(s.viewer,true);personal(s,"Etc/UTC",600,720);clearInvocations(profiles);assertEquals(404,s.viewer.send("GET","/me/matches/teams/"+s.team+"/positions/DEV?expectedRecruitmentVersion=5",null,false,null).statusCode());verifyNoInteractions(profiles);db.update("DELETE FROM team_submission_schedule_slots WHERE submission_id=?",s.submission);assertEquals("UNKNOWN",check(s));verifyNoInteractions(profiles);}
    @Test void strictSelfOnlyConsentAndCsrf()throws Exception{
        var c=account();var initial=data(c.send("GET",TIME_CONSENT,null,false,null));assertEquals(0,initial.get("version").asLong());assertFalse(initial.get("useForMatching").asBoolean());assertEquals(2,initial.size());
        assertEquals(401,new Client().send("GET",TIME_CONSENT,null,false,null).statusCode());assertEquals(400,c.send("GET",TIME_CONSENT+"?userId="+c.user,null,false,null).statusCode());assertEquals(403,c.send("PUT",TIME_CONSENT,Map.of("expectedVersion",0,"useForMatching",true),false,null).statusCode());
        for(Object use:List.of("true",1))assertEquals(400,c.send("PUT",TIME_CONSENT,Map.of("expectedVersion",0,"useForMatching",use),true,null).statusCode());
        assertEquals(400,c.send("PUT",TIME_CONSENT,Map.of("expectedVersion",0.0,"useForMatching",true),true,null).statusCode());assertEquals(400,c.send("PUT",TIME_CONSENT,Map.of("expectedVersion",0,"useForMatching",true,"actorId",c.user),true,null).statusCode());
        timeGrant(c,true);var admin=account("ADMIN");assertFalse(data(admin.send("GET",TIME_CONSENT,null,false,null)).get("useForMatching").asBoolean());
    }
    @Test void onlyAdultCanEnableButTeenCanRevoke()throws Exception{
        var c=account();timeGrant(c,true);assertEquals(409,c.send("PUT",TIME_CONSENT,Map.of("expectedVersion",0,"useForMatching",false),true,null).statusCode());db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);assertEquals(0,consents.permitted(c.user));
        assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(c.user,new com.competitionpartner.modules.user.dto.SportTimeConsentDtos.Update(1L,true)));assertFalse(consentService.save(c.user,new com.competitionpartner.modules.user.dto.SportTimeConsentDtos.Update(1L,false)).useForMatching());
    }
    @Test void concurrentFirstGrantOnlyOneVersionWins()throws Exception{
        var c=account();var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try{var jobs=new ArrayList<Future<Integer>>();for(int i=0;i<2;i++)jobs.add(pool.submit(()->{ready.countDown();go.await();return c.send("PUT",TIME_CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null).statusCode();}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var codes=new ArrayList<Integer>();for(var j:jobs)codes.add(j.get(30,TimeUnit.SECONDS));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
        assertEquals(1,data(c.send("GET",TIME_CONSENT,null,false,null)).get("version").asLong());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_sport_time_matching_consents WHERE user_id=?",Integer.class,c.user));
    }
    @Test void adultOrAccountStatusLossStopsPermittedUse()throws Exception{
        var c=account();timeGrant(c,true);assertEquals(1,consents.permitted(c.user));db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(0,consents.permitted(c.user));assertEquals(401,c.send("GET",TIME_CONSENT,null,false,null).statusCode());
    }
    @Test void sqlConstraintsAndExhaustedVersionRejectChanges()throws Exception{
        var c=account();timeGrant(c,true);assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE user_sport_time_matching_consents SET version=0 WHERE user_id=?",c.user));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE user_sport_time_matching_consents SET use_for_matching=2 WHERE user_id=?",c.user));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO user_sport_time_matching_consents VALUES(9223372036854775807,1,FALSE,UTC_TIMESTAMP(6))"));db.update("UPDATE user_sport_time_matching_consents SET version=9223372036854775807 WHERE user_id=?",c.user);assertThrows(com.competitionpartner.common.ApiException.class,()->consentService.save(c.user,new com.competitionpartner.modules.user.dto.SportTimeConsentDtos.Update(Long.MAX_VALUE,false)));
    }
    @Test void openApiKeepsIndependentConsentSchema()throws Exception{
        var r=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,r.statusCode());var spec=json.readTree(r.body());assertTrue(spec.at("/components/schemas").has("SportTimeMatchingConsent"));assertTrue(spec.at("/components/schemas").has("SportPositionMatchingConsent"));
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
        revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,registration_closes_at) VALUES(?,?,'自动化团队赛事（非真实）','SPORTS','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED',?)",scope,owner.user,Timestamp.from(NOW.plusSeconds(35*86400)));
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
        for(long user:users){db.update("DELETE FROM user_availability WHERE user_id=?",user);db.update("DELETE FROM user_sport_time_matching_consents WHERE user_id=?",user);db.update("DELETE FROM user_sport_level_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_level_matching_consents WHERE user_id=?",user);db.update("DELETE FROM user_sport_position_choices WHERE user_id=?",user);db.update("DELETE FROM user_sport_position_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_position_matching_consents WHERE user_id=?",user);db.update("DELETE FROM user_sport_choices WHERE user_id=?",user);db.update("DELETE FROM user_sport_preferences WHERE user_id=?",user);db.update("DELETE FROM user_sport_matching_consents WHERE user_id=?",user);}for(long sport:sportIds){db.update("DELETE FROM matching_sport_scale_levels WHERE scale_id IN (SELECT id FROM matching_sport_level_scales WHERE sport_id=?)",sport);db.update("DELETE FROM matching_sport_level_scales WHERE sport_id=?",sport);db.update("DELETE FROM matching_sport_positions WHERE sport_id=?",sport);db.update("DELETE FROM matching_sports WHERE id=?",sport);}
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(28*86400).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}


}
