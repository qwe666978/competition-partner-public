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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000","app.position-location-draft.reads-per-minute=1000"})
class PositionLocationDraftApiIT {
    @Test void auditFailureRestoresCityLinksAndReceiptCanRetry()throws Exception{
        var c=account();long t=prepared(c);String id=city(true);data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",id))),true,key()));var original=requirement(c,t);db.update("INSERT INTO team_draft_events(team_id,version,actor_id) VALUES(?,4,?)",t,c.user);String k=key();assertEquals(500,c.send("PUT",path(t),location(3),true,k).statusCode());assertEquals(original,requirement(c,t));assertEquals(3,view(c,t).get("teamVersion").asLong());db.update("DELETE FROM team_draft_events WHERE team_id=? AND version=4",t);data(c.send("PUT",path(t),location(3),true,k));assertEquals(0,requirement(c,t).get("cities").size());
    }
    @Test void omittedRolesKeepPrivateRulesButDoNotEnterNewSnapshot()throws Exception{
        var c=account();long t=prepared(c);var two=recruitmentBody();two.put("expectedVersion",2);two.put("positions",List.of(Map.of("code","DEV","title","开发","targetCount",1,"skills",List.of()),Map.of("code","DESIGN","title","设计","targetCount",2,"skills",List.of())));data(c.send("PUT",recruitment(t),two,true,key()));String id=city(true);data(c.send("PUT",path(t),location(3,List.of(item("DEV","ANY_CITY"),item("DESIGN","SELECTED_CITIES",id))),true,key()));long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DESIGN'",Long.class,t);var one=recruitmentBody();one.put("expectedVersion",4);one.put("omittedPositionCodes",List.of("DESIGN"));data(c.send("PUT",recruitment(t),one,true,key()));assertEquals(1,view(c,t).get("positions").size());db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",id);long submitted=submitAt(c,t,5).get("id").asLong();assertEquals(1,snapshot(c,t,submitted).get("positions").size());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM team_position_location_cities WHERE position_id=?",Integer.class,position));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_submission_position_location_cities WHERE submission_id=?",Integer.class,submitted));
    }
    @Test void concurrentSaveAndSubmitCannotFreezeMixedVersion()throws Exception{
        var c=account();long t=prepared(c);var go=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var save=pool.submit(()->{go.await();return c.send("PUT",path(t),location(2),true,key());});var submit=pool.submit(()->{go.await();return c.send("POST",submissions(t),Map.of("expectedVersion",2,"eligibilityAcknowledged",true),true,key());});go.countDown();var saved=save.get(20,TimeUnit.SECONDS);var submitted=submit.get(20,TimeUnit.SECONDS);if(saved.statusCode()==200){assertEquals(409,submitted.statusCode());long id=submitAt(c,t,3).get("id").asLong();assertEquals("ANY_CITY",frozen(c,t,id).get("mode").asText());}else{assertEquals(409,saved.statusCode());assertEquals(200,submitted.statusCode());assertEquals("UNKNOWN",frozen(c,t,data(submitted).get("id").asLong()).get("mode").asText());}}finally{pool.shutdownNow();}
    }
    @Test void approvalAlsoHoldsCityLockUntilCommit()throws Exception{
        var c=account();long t=prepared(c);String city=city(true);data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",city))),true,key()));long id=submitAt(c,t,3).get("id").asLong();var reviewer=account("MODERATOR");String route="/admin/team-recruitment-submissions/"+id;data(reviewer.send("POST",route+"/claim",Map.of("expectedVersion",1),true,key()));var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var started=new CountDownLatch(1);NotificationService target=AopTestUtils.getUltimateTargetObject(notifications);doAnswer(i->{entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return i.callRealMethod();}).when(target).publishRecruitmentApproval(anyLong(),anyLong(),anyLong(),anyLong(),anyLong());var pool=Executors.newFixedThreadPool(2);try{var approval=pool.submit(()->reviewer.send("POST",route+"/approve",approval(),true,key()));assertTrue(entered.await(10,TimeUnit.SECONDS));var disable=pool.submit(()->{started.countDown();return db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",city);});assertTrue(started.await(5,TimeUnit.SECONDS));assertThrows(TimeoutException.class,()->disable.get(200,TimeUnit.MILLISECONDS));release.countDown();assertEquals(200,approval.get(20,TimeUnit.SECONDS).statusCode());assertEquals(1,disable.get(20,TimeUnit.SECONDS));assertEquals(200,new Client().send("GET","/teams/"+t,null,false,null).statusCode());}finally{release.countDown();pool.shutdownNow();reset(target);}
    }
    @Test void disabledCityDoesNotPreventReviewerRejectingWithReason()throws Exception{
        var c=account();long t=prepared(c);String city=city(true);data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",city))),true,key()));long id=submitAt(c,t,3).get("id").asLong();var reviewer=account("MODERATOR");String route="/admin/team-recruitment-submissions/"+id;data(reviewer.send("POST",route+"/claim",Map.of("expectedVersion",1),true,key()));db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",city);assertEquals("REJECTED",data(reviewer.send("POST",route+"/reject",Map.of("expectedVersion",2,"reason","合成测试要求纠正已停用地点"),true,key())).get("state").asText());
    }
    @Test void archivedExpiredAndMaximumTeamVersionCannotSave()throws Exception{
        var c=account();long t=prepared(c);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",scope);assertEquals(404,c.send("PUT",path(t),location(2),true,key()).statusCode());db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",scope);when(clock.instant()).thenReturn(NOW.plusSeconds(1801));assertEquals(409,c.send("PUT",path(t),location(2),true,key()).statusCode());when(clock.instant()).thenReturn(NOW);db.update("UPDATE teams SET version=? WHERE id=?",Long.MAX_VALUE,t);assertEquals(409,c.send("PUT",path(t),location(Long.MAX_VALUE),true,key()).statusCode());
    }
    @Test void unknownDoesNotInferOldTextAndThreeStatesAreDistinct()throws Exception{
        var c=account();long t=prepared(c);assertEquals("UNKNOWN",requirement(c,t).get("mode").asText());long v=2;
        for(String mode:List.of("ANY_CITY","SELECTED_CITIES","UNKNOWN")){String[] ids=mode.equals("SELECTED_CITIES")?new String[]{city(true)}:new String[0];data(c.send("PUT",path(t),location(v++,List.of(item("DEV",mode,ids))),true,key()));assertEquals(mode,requirement(c,t).get("mode").asText());}
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_position_location_drafts WHERE position_id=?",Integer.class,position(t)));
    }
    @Test void onlyOneToFiveDifferentEnabledIdsAreAllowed()throws Exception{
        var c=account();long t=prepared(c);String id=city(true),disabled=city(false);var bad=List.of(item("DEV","SELECTED_CITIES"),item("DEV","UNKNOWN",id),item("DEV","ANY_CITY",id),item("DEV","SELECTED_CITIES",id,id),item("DEV","SELECTED_CITIES","0"),item("DEV","SELECTED_CITIES","01"),item("DEV","SELECTED_CITIES","9223372036854775808"),item("DEV","SELECTED_CITIES",id,"2","3","4","5","6"));
        for(var value:bad)assertEquals(400,c.send("PUT",path(t),location(2,List.of(value)),true,key()).statusCode(),value.toString());
        for(String value:List.of(disabled,"9223372036854775807"))assertEquals(409,c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",value))),true,key()).statusCode());
        var ids=new String[]{id,city(true),city(true),city(true),city(true)};data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",ids))),true,key()));assertEquals(5,requirement(c,t).get("cities").size());
    }
    @Test void completeRoleSetAndCanonicalCityOrderingProtectIdempotency()throws Exception{
        var c=account();long t=prepared(c);String a=city(true),b=city(true);String k=key();var first=data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",b,a))),true,k));assertEquals(first,data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",a,b))),true,k)));assertEquals(409,c.send("PUT",path(t),location(2),true,k).statusCode());
        for(var items:List.of(List.of(),List.of(item("OTHER","UNKNOWN")),List.of(item("DEV","UNKNOWN"),item("DEV","ANY_CITY"))))assertEquals(400,c.send("PUT",path(t),location(3,items),true,key()).statusCode());
        assertEquals(2,count("team_draft_events",t));
    }
    @Test void guestAdminMemberAndCsrfCannotBypassCurrentCaptain()throws Exception{
        var c=account();long t=prepared(c);var m=account();member(m,t);for(var other:List.of(m,account("ADMIN"))){assertEquals(404,other.send("GET",path(t),null,false,null).statusCode());assertEquals(404,other.send("PUT",path(t),location(2),true,key()).statusCode());}assertEquals(401,new Client().send("GET",path(t),null,false,null).statusCode());assertEquals(403,c.send("PUT",path(t),location(2),false,key()).statusCode());
    }
    @Test void strictTransportRejectsOverridesNumericIdsModesAndUnknownFields()throws Exception{
        var c=account();long t=prepared(c);var extra=new LinkedHashMap<>(location(2));extra.put("actorId",c.user);assertEquals(400,c.send("PUT",path(t),extra,true,key()).statusCode());
        for(Object mode:List.of(1,true,"ONLINE","any_city"))assertEquals(400,c.send("PUT",path(t),location(2,List.of(Map.of("positionCode","DEV","mode",mode,"cityIds",List.of()))),true,key()).statusCode());
        assertEquals(400,c.send("PUT",path(t),location(2,List.of(Map.of("positionCode","DEV","mode","SELECTED_CITIES","cityIds",List.of(1)))),true,key()).statusCode());
        assertEquals(400,c.send("PUT",path(t),location(2),true,null).statusCode());for(String query:List.of("?actorId=1","?page=1"))assertEquals(400,c.send("GET",path(t)+query,null,false,null).statusCode());assertEquals(400,c.send("GET","/me/teams/01/position-location-draft",null,false,null).statusCode());
    }
    @Test void unsupportedDomainsCannotPretendToSupportKnowledgeLocation()throws Exception{
        var c=account();long t=prepared(c);for(String domain:List.of("SPORTS","ESPORTS","OTHER")){db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",domain,revision);assertEquals(400,c.send("PUT",path(t),location(2),true,key()).statusCode());}
        for(String domain:List.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS")){db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",domain,revision);data(c.send("PUT",path(t),location(view(c,t).get("teamVersion").asLong()),true,key()));}
    }
    @Test void disabledCitiesCanBeReadAndCorrectedButNotSavedOrSubmitted()throws Exception{
        var c=account();long t=prepared(c);String id=city(true);var body=location(2,List.of(item("DEV","SELECTED_CITIES",id)));String k=key();var receipt=data(c.send("PUT",path(t),body,true,k));db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",id);
        assertEquals(id,view(c,t).get("positions").get(0).get("unavailableCityIds").get(0).asText());assertEquals(receipt,data(c.send("PUT",path(t),body,true,k)));assertEquals(409,c.send("PUT",path(t),location(3,List.of(item("DEV","SELECTED_CITIES",id))),true,key()).statusCode());assertEquals(409,c.send("POST",submissions(t),Map.of("expectedVersion",3,"eligibilityAcknowledged",true),true,key()).statusCode());assertEquals(3,view(c,t).get("teamVersion").asLong());data(c.send("PUT",path(t),location(3),true,key()));submitAt(c,t,4);
    }
    @Test void frozenHistoryNeverBorrowsCurrentDraftOrCurrentCityStatus()throws Exception{
        var c=account();long t=prepared(c);long old=submitAt(c,t,2).get("id").asLong();data(c.send("POST",submissions(t)+"/"+old+"/withdraw",Map.of("expectedVersion",3,"reason","合成地点补充"),true,key()));String id=city(true);data(c.send("PUT",path(t),location(4,List.of(item("DEV","SELECTED_CITIES",id))),true,key()));assertEquals("UNKNOWN",frozen(c,t,old).get("mode").asText());long fresh=submitAt(c,t,5).get("id").asLong();var frozen=frozen(c,t,fresh);db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",id);assertEquals(frozen,frozen(c,t,fresh));assertEquals("合成城市（非正式词典）",frozen.get("cities").get(0).get("cityName").asText());
    }
    Map<String,Object> approval(){return Map.of("expectedVersion",2,"reason","合成独立审核，非人工核验","checks",Map.of("sourceChecked",true,"eligibilityChecked",true,"positionsChecked",true,"contentSafetyChecked",true));}
    @Test void disabledCityBlocksPendingApprovalButNotRejectionOrWithdrawal()throws Exception{
        var c=account();long t=prepared(c);String city=city(true);data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",city))),true,key()));long id=submitAt(c,t,3).get("id").asLong();var reviewer=account("MODERATOR");var other=account("MODERATOR");String route="/admin/team-recruitment-submissions/"+id;data(reviewer.send("POST",route+"/claim",Map.of("expectedVersion",1),true,key()));assertEquals("SELECTED_CITIES",data(reviewer.send("GET",route,null,false,null)).get("snapshot").get("positions").get(0).get("locationRequirement").get("mode").asText());assertEquals(404,other.send("GET",route,null,false,null).statusCode());db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",city);
        var ready=data(reviewer.send("GET",route+"/readiness",null,false,null));assertFalse(ready.get("automaticChecksPassed").asBoolean());assertTrue(ready.get("issues").toString().contains("LOCATION_CITY_UNAVAILABLE"));assertEquals(409,reviewer.send("POST",route+"/approve",approval(),true,key()).statusCode());data(c.send("POST",submissions(t)+"/"+id+"/withdraw",Map.of("expectedVersion",4,"reason","合成纠正停用地点"),true,key()));
    }
    @Test void disablingAfterApprovalDoesNotUnpublishAndDoesNotBecomeJoinGate()throws Exception{
        var c=account();long t=prepared(c);String id=city(true);data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",id))),true,key()));long submitted=submitAt(c,t,3).get("id").asLong();approve(account("MODERATOR"),submitted);db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",id);var pub=data(new Client().send("GET","/teams/"+t,null,false,null));assertFalse(pub.toString().contains("locationRequirement"));var applicant=account();long request=data(applicant.send("POST","/teams/"+t+"/applications",Map.of("expectedRecruitmentVersion",4,"positionCode","DEV","message","合成申请，未填写个人城市","eligibilityAcknowledged",true),true,key())).get("id").asLong();data(c.send("POST","/me/teams/"+t+"/applications/"+request+"/approve",Map.of("expectedVersion",1,"reason","合成批准","eligibilityAcknowledged",true),true,key()));assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,t));
    }
    @Test void notificationFailureRollsBackAndSameKeyCanRetry()throws Exception{
        var c=account();long t=prepared(c);String id=city(true),k=key();var input=location(2,List.of(item("DEV","SELECTED_CITIES",id)));doThrow(new IllegalStateException("Synthetic notification failure")).when((NotificationService)AopTestUtils.getUltimateTargetObject(notifications)).publishTeamDraft(anyLong(),anyLong(),anyLong(),anyLong(),anyLong());assertEquals(500,c.send("PUT",path(t),input,true,k).statusCode());assertEquals("UNKNOWN",requirement(c,t).get("mode").asText());assertEquals(2,view(c,t).get("teamVersion").asLong());reset((NotificationService)AopTestUtils.getUltimateTargetObject(notifications));data(c.send("PUT",path(t),input,true,k));
    }
    @Test void freezeFailureRollsBackSubmissionAndAllowsRetry()throws Exception{
        var c=account();long t=prepared(c);String id=city(true);data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",id))),true,key()));String k=key();doThrow(new IllegalStateException("Synthetic submit failure")).when((NotificationService)AopTestUtils.getUltimateTargetObject(notifications)).publishTeamSubmission(anyLong(),anyLong(),anyLong(),anyLong(),anyLong(),anyString());var input=Map.of("expectedVersion",3,"eligibilityAcknowledged",true);assertEquals(500,c.send("POST",submissions(t),input,true,k).statusCode());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_recruitment_submissions WHERE team_id=?",Integer.class,t));assertEquals(3,view(c,t).get("teamVersion").asLong());reset((NotificationService)AopTestUtils.getUltimateTargetObject(notifications));var submitted=data(c.send("POST",submissions(t),input,true,k));assertEquals(id,frozen(c,t,submitted.get("id").asLong()).get("cities").get(0).get("id").asText());
    }
    @Test void concurrentSameKeyReplaysAndDifferentKeysHaveOneWinner()throws Exception{race(false);race(true);}
    void race(boolean different)throws Exception{
        var c=account();long t=prepared(c);String k=key();var go=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var first=pool.submit(()->{go.await();return c.send("PUT",path(t),location(2),true,k);});var second=pool.submit(()->{go.await();return c.send("PUT",path(t),location(2),true,different?key():k);});go.countDown();var codes=new ArrayList<>(List.of(first.get(20,TimeUnit.SECONDS).statusCode(),second.get(20,TimeUnit.SECONDS).statusCode()));Collections.sort(codes);assertEquals(different?List.of(200,409):List.of(200,200),codes);assertEquals(3,view(c,t).get("teamVersion").asLong());}finally{pool.shutdownNow();}
    }
    @Test void citySelectionShareLockOrdersConcurrentDisable()throws Exception{
        var c=account();long t=prepared(c);String id=city(true);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);doAnswer(inv->{entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));return inv.callRealMethod();}).when((NotificationService)AopTestUtils.getUltimateTargetObject(notifications)).publishTeamDraft(anyLong(),anyLong(),anyLong(),anyLong(),anyLong());var pool=Executors.newFixedThreadPool(2);try{var save=pool.submit(()->c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",id))),true,key()));assertTrue(entered.await(10,TimeUnit.SECONDS));var disable=pool.submit(()->db.update("UPDATE matching_cities SET enabled=FALSE WHERE id=?",id));assertThrows(TimeoutException.class,()->disable.get(200,TimeUnit.MILLISECONDS));release.countDown();assertEquals(200,save.get(20,TimeUnit.SECONDS).statusCode());assertEquals(1,disable.get(20,TimeUnit.SECONDS));assertEquals(1,view(c,t).get("positions").get(0).get("unavailableCityIds").size());}finally{release.countDown();pool.shutdownNow();reset((NotificationService)AopTestUtils.getUltimateTargetObject(notifications));}
    }
    @Test void captainChangeAndIllegalStatesRejectNewWriteAndOldReplay()throws Exception{
        var c=account();long t=prepared(c);String k=key();data(c.send("PUT",path(t),location(2),true,k));var next=account();member(next,t);db.update("UPDATE teams SET captain_id=? WHERE id=?",next.user,t);assertEquals(404,c.send("PUT",path(t),location(2),true,k).statusCode());long id=submitAt(next,t,3).get("id").asLong();assertEquals(409,next.send("PUT",path(t),location(4),true,key()).statusCode());assertEquals("ANY_CITY",frozen(next,t,id).get("mode").asText());
    }
    @Test void databaseLimitsCitySlotsAndProtectsReferences()throws Exception{
        var c=account();long t=prepared(c);String id=city(true);long p=position(t);assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_position_location_drafts VALUES(?,'UNKNOWN')",p));data(c.send("PUT",path(t),location(2,List.of(item("DEV","SELECTED_CITIES",id))),true,key()));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("DELETE FROM matching_cities WHERE id=?",id));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_position_location_cities VALUES(?,9223372036854775807,2)",p));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE team_position_location_cities SET slot=6 WHERE position_id=?",p));long sub=submitAt(c,t,3).get("id").asLong();assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("INSERT INTO team_submission_position_location_rules VALUES(?,9223372036854775807,'ANY_CITY')",sub));
    }
    @Test void privateReadsAreNoStoreAndHaveNoPublicAlias()throws Exception{
        var c=account();long t=prepared(c);var r=c.send("GET",path(t),null,false,null);assertTrue(r.headers().firstValue("Cache-Control").orElse("").contains("no-store"));assertEquals(404,c.send("GET","/teams/"+t+"/position-location-draft",null,false,null).statusCode());
    }
    String path(long team){return "/me/teams/"+team+"/position-location-draft";}
    Map<String,Object> item(String code,String mode,String... ids){return Map.of("positionCode",code,"mode",mode,"cityIds",List.of(ids));}
    Map<String,Object> location(long v){return location(v,List.of(item("DEV","ANY_CITY")));}
    Map<String,Object> location(long v,List<?> items){return Map.of("expectedVersion",v,"positions",items);}
    JsonNode view(Client c,long t)throws Exception{return data(c.send("GET",path(t),null,false,null));}
    JsonNode requirement(Client c,long t)throws Exception{return view(c,t).get("positions").get(0).get("locationRequirement");}
    JsonNode frozen(Client c,long t,long id)throws Exception{return snapshot(c,t,id).get("positions").get(0).get("locationRequirement");}
    long position(long t){return db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,t);}
    String city(boolean enabled){long id=insert("INSERT INTO matching_cities(region_name,city_name,enabled,version,created_at,updated_at) VALUES(?,?,?,1,NOW(6),NOW(6))","合成地区-"+key(),"合成城市（非正式词典）",enabled);cityIds.add(id);db.update("INSERT INTO matching_city_events VALUES(?,1,?,'CREATED','测试夹具，非人工核验',NOW(6))",id,users.get(0));return Long.toString(id);}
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
        var c=new Client();c.token();String email="position-location-"+key()+"@example.invalid";
        c.user=Long.parseLong(data(c.send("POST","/auth/register",Map.of("email",email,"password",PASSWORD,"nickname","自动化岗位地点测试","ageBand","ADULT"),true,null)).get("id").asText());users.add(c.user);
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
    final List<Long> cityIds=new ArrayList<>();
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
        for(long city:cityIds){db.update("DELETE FROM matching_city_events WHERE city_id=?",city);db.update("DELETE FROM matching_cities WHERE id=?",city);}
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=?",user);db.update("DELETE FROM user_match_preferences WHERE user_id=?",user);db.update("DELETE FROM user_roles WHERE user_id=?",user);db.update("DELETE FROM user_profiles WHERE user_id=?",user);db.update("DELETE FROM users WHERE id=?",user);}
    }
    Map<String,Object> body(){var b=new LinkedHashMap<String,Object>();b.put("expectedCompetitionRevisionId",revision);b.put("name","私有团队（自动化演示）");b.put("goal","测试事务，不是真实招募");b.put("capacity",3);b.put("recruitmentDeadline",NOW.plusSeconds(1800).toString());b.put("eligibilityAcknowledged",true);return b;}
    HttpResponse<String> create(Client c,Map<String,Object> b,String key) throws Exception {return c.send("POST","/competitions/"+scope+"/teams",b,true,key);}
    long create(Client c) throws Exception {return data(create(c,body(),key())).get("id").asLong();}
}
