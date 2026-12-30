package com.competitionpartner;
import com.competitionpartner.modules.resume.mapper.PublicationSettingsMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000","app.test.publication-settings=true"})
class PublicationSettingsApiIT extends ExperienceApiSupport {
 @MockitoSpyBean PublicationSettingsMapper settings;
 @AfterEach void resetSettings(){reset(settings);}
 String path(String id){return "/me/experiences/"+id+"/publication-settings";}
 Map<String,Object> body(long v,long content,boolean enabled,List<String> fields){return Map.of("expectedVersion",v,"expectedContentVersion",content,"enabled",enabled,"fields",fields,"policyVersion","RESUME_PUBLICATION_V1","consentAccepted",enabled);}
 JsonNode save(Client c,String id,long v,long content,boolean on,List<String> fields,String k)throws Exception{return data(c.send("POST",path(id),body(v,content,on,fields),k,true),200);}
 JsonNode preview(Client c,String id)throws Exception{return data(c.send("GET",path(id)+"/preview",null,null,false),200);}
 @Test void defaultIsPrivateAndPreparedPreviewUsesMinimalSelectedProjection()throws Exception{
  var c=account();String id=createId(c);var initial=data(c.send("GET",path(id),null,null,false),200);assertEquals(0,initial.get("version").asInt());assertFalse(initial.get("enabled").asBoolean());assertTrue(preview(c,id).get("content").isNull());
  save(c,id,0,1,true,List.of("ROLE"),key());var p=preview(c,id);assertEquals("PREPARED",p.get("settings").get("state").asText());assertFalse(p.get("settings").get("publicAvailable").asBoolean());
  var content=p.get("content");assertTrue(content.get("resultText").isNull());assertTrue(content.get("startDate").isNull());assertEquals(0,content.get("awards").size());assertFalse(p.toString().contains("email"));assertFalse(p.toString().contains("fileId"));assertFalse(p.toString().contains("association"));
  assertEquals("PRIVATE",data(c.send("GET","/me/experiences/"+id,null,null,false),200).get("visibility").asText());
 }
 @Test void contentAndAwardRevisionsSuspendWithoutCopyingOrPublishingNewContent()throws Exception{
  var c=account();String id=createId(c);save(c,id,0,1,true,List.of("RESULT"),key());data(patch(c,id,1,"合成新版",key()),200);
  assertEquals("STALE",preview(c,id).get("settings").get("state").asText());assertTrue(preview(c,id).get("content").isNull());
  assertEquals(409,c.send("POST",path(id),body(1,1,true,List.of()),key(),true).statusCode());save(c,id,1,2,true,List.of("AWARDS"),key());
  data(c.send("POST","/me/experiences/"+id+"/awards",Map.of("expectedVersion",2,"name","合成奖项","levelText",""),key(),true),200);
  assertEquals("STALE",preview(c,id).get("settings").get("state").asText());save(c,id,2,3,true,List.of("AWARDS"),key());
  var a=preview(c,id).get("content").get("awards").get(0);assertEquals("USER_CLAIM",a.get("sourceType").asText());assertFalse(a.has("awardId"));assertFalse(a.has("createdAt"));
 }
 @Test void ownerAuthorizationCsrfAndNoPublicEndpointRemainEnforced()throws Exception{
  var c=account();var other=account();String id=createId(c);db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();
  assertEquals(404,other.send("GET",path(id),null,null,false).statusCode());assertEquals(404,other.send("POST",path(id),body(0,1,true,List.of()),key(),true).statusCode());assertEquals(404,other.send("GET",path(id)+"/preview",null,null,false).statusCode());
  assertEquals(403,c.send("POST",path(id),body(0,1,true,List.of()),key(),false).statusCode());var guest=new Client();guest.token();assertEquals(401,guest.send("GET",path(id)+"/preview",null,null,false).statusCode());
  assertEquals(400,c.send("GET",path(id)+"?owner=1",null,null,false).statusCode());var forged=new HashMap<>(body(0,1,true,List.of()));forged.put("ownerId",other.user);assertEquals(400,c.send("POST",path(id),forged,key(),true).statusCode());
 }
 @Test void minorCannotEnableButCanCloseAndDisabledAccountCannotBypassSession()throws Exception{
  var c=account();String id=createId(c);save(c,id,0,1,true,List.of("ROLE"),key());db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);
  assertEquals("AGE_RESTRICTED",preview(c,id).get("settings").get("state").asText());assertEquals(403,c.send("POST",path(id),body(1,1,true,List.of()),key(),true).statusCode());
  save(c,id,1,1,false,List.of("ROLE"),key());assertEquals("DISABLED",preview(c,id).get("settings").get("state").asText());db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.send("GET",path(id),null,null,false).statusCode());
 }
 @Test void oldEnableReceiptNeverReenablesAfterClosingAndChangingTheBodyConflicts()throws Exception{
  var c=account();String id=createId(c),k=key();var receipt=save(c,id,0,1,true,List.of("ROLE"),k);save(c,id,1,1,false,List.of("ROLE"),key());
  assertEquals(receipt,save(c,id,0,1,true,List.of("ROLE"),k));assertEquals("DISABLED",preview(c,id).get("settings").get("state").asText());assertEquals(409,c.send("POST",path(id),body(0,1,true,List.of("RESULT")),k,true).statusCode());
 }
 @Test void concurrentSameKeyReturnsOneReceiptAndOneSettingsVersion() throws Exception {
  var c = account();
  String id = createId(c), operationKey = key();
  var pool = Executors.newFixedThreadPool(2);
  try {
   var start = new CountDownLatch(1);
   Callable<JsonNode> request = () -> {
    start.await();
    return save(c, id, 0, 1, true, List.of("ROLE"), operationKey);
   };
   var first = pool.submit(request);
   var second = pool.submit(request);
   start.countDown();
   assertEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
   assertEquals(1, data(c.send("GET", path(id), null, null, false), 200).get("version").asInt());
   assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM experience_publication_commands WHERE experience_id=?", Integer.class, id));
  } finally {
   pool.shutdownNow();
  }
 }

 @Test void concurrentFirstWritesHaveOneWinnerAndReceiptFailureRollsBack()throws Exception{
  var c=account();String id=createId(c);var pool=Executors.newFixedThreadPool(2);try{var start=new CountDownLatch(1);var x=pool.submit(()->{start.await();return c.send("POST",path(id),body(0,1,true,List.of()),key(),true).statusCode();});var y=pool.submit(()->{start.await();return c.send("POST",path(id),body(0,1,false,List.of()),key(),true).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);}finally{pool.shutdownNow();}
  String second=createId(c),k=key();doThrow(new IllegalStateException("synthetic receipt failure")).when(settings).remember(anyString(),anyString(),anyString(),any(),any());assertEquals(500,c.send("POST",path(second),body(0,1,true,List.of()),k,true).statusCode());reset(settings);assertEquals(0,data(c.send("GET",path(second),null,null,false),200).get("version").asInt());save(c,second,0,1,true,List.of(),k);
 }
}
