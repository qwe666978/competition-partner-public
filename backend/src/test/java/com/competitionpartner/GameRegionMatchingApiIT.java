package com.competitionpartner;
import java.util.*;
import java.sql.Timestamp;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.competitionpartner.modules.user.mapper.PersonalGameRegionMapper;
import com.competitionpartner.modules.user.mapper.GameRegionConsentMapper;
import com.competitionpartner.modules.user.service.GameRegionConsentService;
import com.competitionpartner.modules.user.dto.GameRegionConsentDtos;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.game-region-consent.reads-per-minute=1000","app.game-region-consent.writes-per-minute=1000","app.personal-game-regions.reads-per-minute=1000","app.personal-game-regions.writes-per-minute=1000","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.personal-game.reads-per-minute=1000","app.personal-game.writes-per-minute=1000","app.game-platform-consent.reads-per-minute=1000","app.game-platform-consent.writes-per-minute=1000","app.personal-game-platforms.writes-per-minute=1000","app.personal-game-platforms.reads-per-minute=1000","app.team-game-platform.actions-per-minute=1000","app.game-consent.reads-per-minute=1000","app.game-consent.writes-per-minute=1000","app.matching-preview.reads-per-minute=1000","app.teams.actions-per-minute=1000","app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000"})
class GameRegionMatchingApiIT extends GamePlatformMatchingApiIT {
 @MockitoSpyBean PersonalGameRegionMapper regions;
 @MockitoSpyBean GameRegionConsentMapper regionConsents;
 @Autowired GameRegionConsentService regionConsentService;
 static final String REGION_CONSENT="/me/game-region-matching-consent";
 record R(Scenario s,long region) {}
 long region(long platform){return insert("INSERT INTO matching_game_regions(platform_id,code,name,enabled,version,created_at,updated_at) VALUES(?,?,'合成区服，非真实资料',TRUE,1,?,?)",platform,"R_"+key().replace("-",""),Timestamp.from(NOW),Timestamp.from(NOW));}
 R setupRegion()throws Exception{
  var s=scenario();profile(s,"SELECTED",s.platform());grant(s.viewer(),true);
  long region=region(s.platform());
  db.update("INSERT INTO team_submission_game_regions(submission_id,team_id,platform_id,region_id,code,name) VALUES(?,?,?,?,'SYNTHETIC','合成冻结区服')",s.submission(),s.team(),s.platform(),region);
  return new R(s,region);
 }
 void grantRegion(Client c,boolean use)throws Exception{
  long v=data(c.send("GET",REGION_CONSENT,null,false,null)).get("version").asLong();
  data(c.send("PUT",REGION_CONSENT,Map.of("expectedVersion",v,"useForMatching",use),true,null));
 }
 void regionProfile(R r,String mode,Long... selected)throws Exception{
  String path="/me/game-region-preferences/"+r.s().platform();
  long v=data(r.s().viewer().send("GET",path,null,false,null)).get("version").asLong();
  data(r.s().viewer().send("PUT",path,Map.of("expectedVersion",v,"mode",mode,"regionIds",Arrays.stream(selected).map(Object::toString).toList()),true,null));
 }
 String regionCheck(R r){return preparation.prepare(r.s().viewer().user,r.s().team(),r.s().submission(),"DEV").orElseThrow().result().hardChecks().stream().filter(h->h.code().equals("ESPORT_REGION")).findFirst().orElseThrow().state().name();}
 @Test void regionDefaultDoesNotWriteOrReadIntent()throws Exception{
  var r=setupRegion();regionProfile(r,"SELECTED",r.region());clearInvocations(regions);
  assertEquals("UNKNOWN",regionCheck(r));verify(regions,never()).find(anyLong(),anyLong());verify(regions,never()).matchingChoices(anyLong(),anyLong());
  assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_game_region_matching_consents",Integer.class));
  var body=data(response(r.s()));assertEquals(7,body.size());assertFalse(body.toString().contains("合成冻结区服"));
 }
 @Test void regionMatrixAndRevocation()throws Exception{
  var r=setupRegion();grantRegion(r.s().viewer(),true);assertEquals("UNKNOWN",regionCheck(r));
  regionProfile(r,"NONE");assertEquals("FAIL",regionCheck(r));assertEquals("EXCLUDED",data(response(r.s())).get("status").asText());
  regionProfile(r,"SELECTED",region(r.s().platform()));assertEquals("FAIL",regionCheck(r));
  regionProfile(r,"SELECTED",r.region());assertEquals("PASS",regionCheck(r));
  grantRegion(r.s().viewer(),false);clearInvocations(regions);assertEquals("UNKNOWN",regionCheck(r));verify(regions,never()).find(anyLong(),anyLong());
  assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM user_game_region_choices WHERE user_id=?",Integer.class,r.s().viewer().user));
  assertTrue(data(r.s().viewer().send("GET",CONSENT,null,false,null)).get("useForMatching").asBoolean());
 }
 @Test void regionParentsAndDisabledReferencesStopPrivateReads()throws Exception{
  var r=setupRegion();regionProfile(r,"SELECTED",r.region());grantRegion(r.s().viewer(),true);
  grant(r.s().viewer(),false);clearInvocations(regions);assertEquals("UNKNOWN",regionCheck(r));verifyNoInteractions(regions);
  grant(r.s().viewer(),true);db.update("UPDATE matching_game_regions SET enabled=FALSE WHERE id=?",r.region());clearInvocations(regions);
  assertEquals("UNKNOWN",regionCheck(r));verify(regions,never()).find(anyLong(),anyLong());
 }
 @Test void regionConsentSessionCsrfIdentityAndStrictTypes()throws Exception{
  var c=account();assertEquals(401,new Client().send("GET",REGION_CONSENT,null,false,null).statusCode());
  assertEquals(403,c.send("PUT",REGION_CONSENT,Map.of("expectedVersion",0,"useForMatching",true),false,null).statusCode());
  assertEquals(400,c.send("GET",REGION_CONSENT+"?userId="+c.user,null,false,null).statusCode());
  for(Object value:List.of("true",1))assertEquals(400,c.send("PUT",REGION_CONSENT,Map.of("expectedVersion",0,"useForMatching",value),true,null).statusCode());
  assertEquals(400,c.send("PUT",REGION_CONSENT,Map.of("expectedVersion",0,"useForMatching",true,"actorId",c.user),true,null).statusCode());
 }
 @Test void regionConcurrentFirstSaveAndTeenRevocation()throws Exception{
  var c=account();var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);
  try{var a=pool.submit(()->{go.await();return c.send("PUT",REGION_CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null).statusCode();});var b=pool.submit(()->{go.await();return c.send("PUT",REGION_CONSENT,Map.of("expectedVersion",0,"useForMatching",true),true,null).statusCode();});go.countDown();var codes=new ArrayList<>(List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
  db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);
  assertThrows(com.competitionpartner.common.ApiException.class,()->regionConsentService.save(c.user,new GameRegionConsentDtos.Update(1L,true)));
  assertEquals(0,regionConsents.permitted(c.user));regionConsentService.save(c.user,new GameRegionConsentDtos.Update(1L,false));
 }
 @Test void regionTransactionRollsBackAfterRealSqlFailure()throws Exception{
  var c=account();grantRegion(c,true);
  doAnswer(call->{db.update("UPDATE user_game_region_matching_consents SET version=version+1,use_for_matching=FALSE WHERE user_id=?",c.user);throw new IllegalStateException("synthetic rollback");}).when(regionConsents).update(eq(c.user),eq(1L),eq(false),any());
  assertThrows(IllegalStateException.class,()->regionConsentService.save(c.user,new GameRegionConsentDtos.Update(1L,false)));
  assertTrue(regionConsents.find(c.user).useForMatching());assertEquals(1,regionConsents.find(c.user).version());
 }
 @AfterEach void cleanupRegions(){
  db.update("DELETE FROM team_submission_game_regions");db.update("DELETE FROM team_game_region_drafts");
  for(long user:users){db.update("DELETE FROM user_game_region_choices WHERE user_id=?",user);db.update("DELETE FROM user_game_region_preferences WHERE user_id=?",user);db.update("DELETE FROM user_game_region_matching_consents WHERE user_id=?",user);}
  for(long game:gameIds)db.update("DELETE r FROM matching_game_regions r JOIN matching_game_platforms p ON p.id=r.platform_id WHERE p.game_id=?",game);
 }
}
