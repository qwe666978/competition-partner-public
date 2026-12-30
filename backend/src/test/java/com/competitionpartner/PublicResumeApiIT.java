package com.competitionpartner;

import com.competitionpartner.modules.resume.mapper.PublicResumeMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000",
    "app.public-resumes.reads-per-minute=1000","app.test.public-resume=true"})
class PublicResumeApiIT extends ExperienceApiSupport {
    @MockitoSpyBean PublicResumeMapper publications;
    @AfterEach void resetPublications() { reset(publications); }
    String path(String id) { return "/me/experiences/"+id+"/publication"; }
    Map<String,Object> profileBody(long version,boolean enabled) {
        return Map.of("expectedVersion",version,"publicName","合成公开名","enabled",enabled,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",enabled);
    }
    JsonNode profile(Client c,long version,boolean enabled) throws Exception {
        return data(c.send("POST","/me/resume-publication",profileBody(version,enabled),key(),true),200);
    }
    void prepare(Client c,String id,long settings,long content,boolean enabled,List<String> fields) throws Exception {
        data(c.send("POST","/me/experiences/"+id+"/publication-settings",Map.of("expectedVersion",settings,"expectedContentVersion",content,
            "enabled",enabled,"fields",fields,"policyVersion","RESUME_PUBLICATION_V1","consentAccepted",enabled),key(),true),200);
    }
    Map<String,Object> publishBody(long version,long profile,long content,long settings) {
        return Map.of("expectedVersion",version,"expectedProfileVersion",profile,"expectedContentVersion",content,
            "expectedSettingsVersion",settings,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",true);
    }
    JsonNode publish(Client c,String id,long version,long profile,long content,long settings) throws Exception {
        return data(c.send("POST",path(id),publishBody(version,profile,content,settings),key(),true),200);
    }
    JsonNode page(Client guest,String publicId) throws Exception { return data(guest.send("GET","/resumes/"+publicId,null,null,false),200); }
    JsonNode state(Client c,String id) throws Exception { return data(c.send("GET",path(id),null,null,false),200); }

    @Test void ownerSummaryFollowsActualVisibilityAndNeverLeaksOtherOwners() throws Exception {
        var c=account();
        String id=createId(c), other=createId(c), foreign=createId(account());
        String root="/me/experiences/statuses?id="+id;
        assertEquals(401,new Client().send("GET",root,null,null,false).statusCode());
        assertEquals(404,c.send("GET",root+"&id="+foreign,null,null,false).statusCode());
        assertEquals(400,c.send("GET",root+"&id="+id,null,null,false).statusCode());
        assertEquals(400,c.send("GET",root+"&owner=1",null,null,false).statusCode());
        assertEquals(400,c.send("GET","/me/experiences/statuses?id=bad",null,null,false).statusCode());
        var initial=data(c.send("GET",root+"&id="+other,null,null,false),200);
        assertEquals(2,initial.size());
        for (var item : initial) {
            assertEquals(4,item.size());
            assertFalse(item.get("publiclyVisible").asBoolean());
            assertEquals("NONE",item.get("materialReview").asText());
        }
        prepare(c,id,0,1,true,List.of());
        profile(c,0,true);
        assertFalse(data(c.send("GET",root,null,null,false),200).get(0).get("publiclyVisible").asBoolean());
        publish(c,id,0,1,1,1);
        assertTrue(data(c.send("GET",root,null,null,false),200).get(0).get("publiclyVisible").asBoolean());
        data(patch(c,id,1,"合成新版",key()),200);
        var changed=data(c.send("GET",root,null,null,false),200).get(0);
        assertEquals(2,changed.get("version").asInt());
        assertFalse(changed.get("publiclyVisible").asBoolean());
    }
    @Test void defaultPrivateAndPreparedNeverPublishesAutomatically() throws Exception {
        var c=account();String id=createId(c);var guest=new Client();
        var initial=data(c.send("GET","/me/resume-publication",null,null,false),200);
        assertTrue(initial.get("publicId").isNull());assertEquals("",initial.get("publicName").asText());assertFalse(initial.get("enabled").asBoolean());
        prepare(c,id,0,1,true,List.of("ROLE"));
        assertEquals(409,c.send("POST",path(id),publishBody(0,1,1,1),key(),true).statusCode());
        var p=profile(c,0,true);String publicId=p.get("publicId").asText();assertNotEquals(Long.toString(c.user),publicId);
        assertEquals(0,page(guest,publicId).get("total").asInt());assertEquals("NOT_PUBLISHED",state(c,id).get("state").asText());
        publish(c,id,0,1,1,1);
        var result=page(guest,publicId);assertEquals(1,result.get("total").asInt());assertEquals("合成公开名",result.get("publicName").asText());
        var keys=new HashSet<String>();result.propertyNames().forEach(keys::add);
        assertEquals(Set.of("publicId","publicName","items","total","page","size"),keys);
        String raw=result.toString();for(String secret:List.of(c.email,"合成私有经历用户","ownerId","experienceId","settingsVersion","fileId","reviewNote","storageKey","association")) assertFalse(raw.contains(secret),secret);
        assertTrue(result.get("items").get(0).get("resultText").isNull());assertEquals("USER_CLAIM",result.get("items").get(0).get("sourceType").asText());
        assertEquals("PRIVATE",data(c.send("GET","/me/experiences/"+id,null,null,false),200).get("visibility").asText());
    }
    @Test void realAwardProjectionIsSelfClaimWithoutPrivateIdentityOrProof() throws Exception {
        var c=account();String id=createId(c);var guest=new Client();
        data(c.send("POST","/me/experiences/"+id+"/awards",Map.of("expectedVersion",1,"name","合成奖项","levelText","合成级别"),key(),true),200);
        prepare(c,id,0,2,true,List.of("AWARDS"));String publicId=profile(c,0,true).get("publicId").asText();publish(c,id,0,1,2,1);
        var award=page(guest,publicId).get("items").get(0).get("awards").get(0);
        var keys=new HashSet<String>();award.propertyNames().forEach(keys::add);
        assertEquals(Set.of("name","levelText","awardedOn","sourceType","verification"),keys);assertEquals("USER_CLAIM",award.get("sourceType").asText());
        assertTrue(award.get("verification").isNull(),"没有独立奖项核验授权时摘要必须为空");
        assertEquals(401,guest.send("GET","/me/experiences/"+id+"/revisions/2/evidence",null,null,false).statusCode());
    }
    @Test void closeReopenRequiresFreshPerEntryConfirmationAndOldReceiptsCannotRestore() throws Exception {
        var c=account();String id=createId(c),openKey=key(),publishKey=key();var guest=new Client();prepare(c,id,0,1,true,List.of());
        var opening=data(c.send("POST","/me/resume-publication",profileBody(0,true),openKey,true),200);String publicId=opening.get("publicId").asText();
        var publishing=data(c.send("POST",path(id),publishBody(0,1,1,1),publishKey,true),200);
        profile(c,1,false);assertEquals(404,guest.send("GET","/resumes/"+publicId,null,null,false).statusCode());
        assertEquals(opening,data(c.send("POST","/me/resume-publication",profileBody(0,true),openKey,true),200));
        assertEquals(404,guest.send("GET","/resumes/"+publicId,null,null,false).statusCode());
        assertEquals(publicId,profile(c,2,true).get("publicId").asText());assertEquals(0,page(guest,publicId).get("total").asInt());
        assertEquals(publishing,data(c.send("POST",path(id),publishBody(0,1,1,1),publishKey,true),200));assertEquals(0,page(guest,publicId).get("total").asInt());
        publish(c,id,1,3,1,1);assertEquals(1,page(guest,publicId).get("total").asInt());
    }
    @Test void contentAndPrivateFieldChangesHideUntilBothVersionsAreReconfirmed() throws Exception {
        var c=account();String id=createId(c);var guest=new Client();prepare(c,id,0,1,true,List.of());String p=profile(c,0,true).get("publicId").asText();publish(c,id,0,1,1,1);
        data(patch(c,id,1,"合成新版",key()),200);assertEquals(0,page(guest,p).get("total").asInt());assertEquals("CONTENT_CHANGED",state(c,id).get("state").asText());
        assertEquals(409,c.send("POST",path(id),publishBody(1,1,2,1),key(),true).statusCode());
        prepare(c,id,1,2,true,List.of());publish(c,id,1,1,2,2);assertEquals(1,page(guest,p).get("total").asInt());
        prepare(c,id,2,2,false,List.of());assertEquals(0,page(guest,p).get("total").asInt());
        prepare(c,id,3,2,true,List.of("ROLE"));assertEquals(0,page(guest,p).get("total").asInt());assertEquals("SETTINGS_CHANGED",state(c,id).get("state").asText());
        publish(c,id,2,1,2,4);assertEquals(1,page(guest,p).get("total").asInt());
    }
    @Test void withdrawalLeavesOtherEntriesAndReplayCannotRepublish() throws Exception {
        var c=account();String a=createId(c),b=createId(c);var guest=new Client();prepare(c,a,0,1,true,List.of());prepare(c,b,0,1,true,List.of());String p=profile(c,0,true).get("publicId").asText();
        String k=key();var receipt=data(c.send("POST",path(a),publishBody(0,1,1,1),k,true),200);publish(c,b,0,1,1,1);
        var withdrawal=data(c.send("POST",path(a)+"/withdraw",Map.of("expectedVersion",1),"withdraw-original-key",true),200);
        assertEquals(1,page(guest,p).get("total").asInt());assertEquals(receipt,data(c.send("POST",path(a),publishBody(0,1,1,1),k,true),200));
        assertEquals("WITHDRAWN",state(c,a).get("state").asText());
        assertEquals(withdrawal,data(c.send("POST",path(a)+"/withdraw",Map.of("expectedVersion",1),"withdraw-original-key",true),200));
        assertEquals(409,c.send("POST",path(a)+"/withdraw",Map.of("expectedVersion",2),k,true).statusCode());
    }
    @Test void eligibilityTransitionsPersistEvenWhenRestoredBeforeAnyHttpRead() throws Exception {
        var c=account();String id=createId(c);var guest=new Client();prepare(c,id,0,1,true,List.of());String p=profile(c,0,true).get("publicId").asText();publish(c,id,0,1,1,1);
        for(String value:List.of("DISABLED","ACTIVE")) db.update("UPDATE users SET status=? WHERE id=?",value,c.user);
        assertEquals(404,guest.send("GET","/resumes/"+p,null,null,false).statusCode());
        assertEquals("RECONFIRM_REQUIRED",data(c.send("GET","/me/resume-publication",null,null,false),200).get("state").asText());
        profile(c,1,true);assertEquals(0,page(guest,p).get("total").asInt());publish(c,id,1,2,1,1);
        for(String age:List.of("TEEN","ADULT")) db.update("UPDATE users SET age_band=? WHERE id=?",age,c.user);
        assertEquals(404,guest.send("GET","/resumes/"+p,null,null,false).statusCode());
        assertEquals(4,db.queryForObject("SELECT resume_eligibility_version FROM users WHERE id=?",Integer.class,c.user));
        profile(c,2,true);assertEquals(0,page(guest,p).get("total").asInt());
    }
    @Test void minorCanWithdrawAndCloseButCannotEnableAndDisabledSessionCannotBypass() throws Exception {
        var c=account();String id=createId(c);prepare(c,id,0,1,true,List.of());String p=profile(c,0,true).get("publicId").asText();publish(c,id,0,1,1,1);var guest=new Client();
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);assertEquals(404,guest.send("GET","/resumes/"+p,null,null,false).statusCode());
        assertEquals(403,c.send("POST","/me/resume-publication",profileBody(1,true),key(),true).statusCode());
        assertEquals(403,c.send("POST",path(id),publishBody(1,1,1,1),key(),true).statusCode());
        data(c.send("POST",path(id)+"/withdraw",Map.of("expectedVersion",1),key(),true),200);profile(c,1,false);
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.send("GET","/me/resume-publication",null,null,false).statusCode());
    }
    @Test void otherUserAndAdminCannotReadOrWritePrivatePublicationAndCsrfIsRequired() throws Exception {
        var c=account();String id=createId(c);var other=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);
        data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();
        for(String method:List.of("GET","POST")) assertEquals(404,other.send(method,path(id),method.equals("POST")?publishBody(0,1,1,1):null,key(),true).statusCode());
        assertEquals(404,other.send("POST",path(id)+"/withdraw",Map.of("expectedVersion",1),key(),true).statusCode());
        assertEquals(403,c.send("POST","/me/resume-publication",profileBody(0,true),key(),false).statusCode());
        assertEquals(403,c.send("POST",path(id),publishBody(0,1,1,1),key(),false).statusCode());
        assertEquals(400,c.send("GET","/me/resume-publication?owner=1",null,null,false).statusCode());
        var forged=new HashMap<>(profileBody(0,true));forged.put("ownerId",other.user);assertEquals(400,c.send("POST","/me/resume-publication",forged,key(),true).statusCode());
    }
    @Test void publicPaginationUnavailableResponsesAndPrivacyHeadersAreStrict() throws Exception {
        var c=account();var guest=new Client();String p=profile(c,0,true).get("publicId").asText();
        for(String suffix:List.of("?page=0","?size=51","?size=1&size=2","?owner=1","?page=01")) assertEquals(400,guest.send("GET","/resumes/"+p+suffix,null,null,false).statusCode());
        var response=guest.send("GET","/resumes/"+p+"?page=2&size=1",null,null,false);assertEquals(0,data(response,200).get("items").size());
        assertEquals("no-store",response.headers().firstValue("Cache-Control").orElse(""));assertTrue(response.headers().firstValue("X-Robots-Tag").orElse("").contains("noindex"));
        var head=guest.send("HEAD","/resumes/"+p,null,null,false);assertEquals(200,head.statusCode());assertTrue(head.body().isEmpty());
        var missing=guest.send("GET","/resumes/"+UUID.randomUUID(),null,null,false);profile(c,1,false);
        var closed=guest.send("GET","/resumes/"+p,null,null,false);assertEquals(404,missing.statusCode());assertEquals(404,closed.statusCode());
        assertEquals(json.readTree(missing.body()).get("code"),json.readTree(closed.body()).get("code"));
    }
    @Test void profileCommandsAreIdempotentAndFailureRollsBackAndPublicNameChangePreservesConfirmedEntries() throws Exception {
        var c=account();String id=createId(c);String k=key();
        doThrow(new IllegalStateException("synthetic receipt failure")).when(publications).rememberProfile(anyLong(),anyString(),anyString(),any(),anyBoolean());
        assertEquals(500,c.send("POST","/me/resume-publication",profileBody(0,true),k,true).statusCode());reset(publications);
        assertEquals(0,data(c.send("GET","/me/resume-publication",null,null,false),200).get("version").asInt());
        var receipt=data(c.send("POST","/me/resume-publication",profileBody(0,true),k,true),200);
        assertEquals(receipt,data(c.send("POST","/me/resume-publication",profileBody(0,true),k,true),200));
        assertEquals(409,c.send("POST","/me/resume-publication",profileBody(0,false),k,true).statusCode());
        prepare(c,id,0,1,true,List.of());publish(c,id,0,1,1,1);
        var renamed=new HashMap<>(profileBody(1,true));renamed.put("publicName","另一个合成公开名");data(c.send("POST","/me/resume-publication",renamed,key(),true),200);
        var page=page(new Client(),receipt.get("publicId").asText());assertEquals("另一个合成公开名",page.get("publicName").asText());assertEquals(1,page.get("total").asInt());
    }
    @Test void entryReceiptFailureRollsBackActualVisibilityAndRetryIsExact() throws Exception {
        var c=account();String id=createId(c);prepare(c,id,0,1,true,List.of());String p=profile(c,0,true).get("publicId").asText(),k=key();
        doThrow(new IllegalStateException("synthetic entry receipt failure")).when(publications).rememberEntry(anyString(),anyString(),anyString(),any(),anyBoolean());
        assertEquals(500,c.send("POST",path(id),publishBody(0,1,1,1),k,true).statusCode());reset(publications);
        assertEquals(0,page(new Client(),p).get("total").asInt());assertEquals(0,state(c,id).get("version").asInt());
        data(c.send("POST",path(id),publishBody(0,1,1,1),k,true),200);assertEquals(1,page(new Client(),p).get("total").asInt());
    }
    @Test void sameKeyConcurrentPublishIsOneEntryAndDifferentKeysRaceOneWinner() throws Exception {
        var c=account();String id=createId(c);prepare(c,id,0,1,true,List.of());profile(c,0,true);String k=key();
        var pool=Executors.newFixedThreadPool(2);
        try {
            var start=new CountDownLatch(1);
            Callable<JsonNode> request=()->{start.await();return data(c.send("POST",path(id),publishBody(0,1,1,1),k,true),200);};
            var a=pool.submit(request);var b=pool.submit(request);start.countDown();assertEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM public_resume_entry_commands WHERE experience_id=?",Integer.class,id));
            var start2=new CountDownLatch(1);
            var x=pool.submit(()->{start2.await();return c.send("POST",path(id),publishBody(1,1,1,1),key(),true).statusCode();});
            var y=pool.submit(()->{start2.await();return c.send("POST",path(id)+"/withdraw",Map.of("expectedVersion",1),key(),true).statusCode();});
            start2.countDown();var codes=new ArrayList<>(List.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);
        } finally { pool.shutdownNow(); }
    }
    @Test void eligibilityTriggerIgnoresUnrelatedChangesAndCannotBeResetByOrdinaryUpdate() throws Exception {
        var c=account();profile(c,0,true);
        db.update("UPDATE users SET security_version=security_version+1,resume_eligibility_version=123 WHERE id=?",c.user);
        assertEquals(0,db.queryForObject("SELECT resume_eligibility_version FROM users WHERE id=?",Integer.class,c.user));
        db.update("UPDATE users SET status='CLOSING' WHERE id=?",c.user);db.update("UPDATE users SET status='ACTIVE',resume_eligibility_version=0 WHERE id=?",c.user);
        assertEquals(2,db.queryForObject("SELECT resume_eligibility_version FROM users WHERE id=?",Integer.class,c.user));
    }
    @Test void profileCloseRacingPublicationAlwaysEndsUnavailable() throws Exception {
        var c=account();String id=createId(c);prepare(c,id,0,1,true,List.of());String p=profile(c,0,true).get("publicId").asText();
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            var publishing=pool.submit(()->{start.await();return c.send("POST",path(id),publishBody(0,1,1,1),key(),true).statusCode();});
            var closing=pool.submit(()->{start.await();return c.send("POST","/me/resume-publication",profileBody(1,false),key(),true).statusCode();});
            start.countDown();assertTrue(List.of(200,409).contains(publishing.get(20,TimeUnit.SECONDS)));assertEquals(200,closing.get(20,TimeUnit.SECONDS));
            assertEquals(404,new Client().send("GET","/resumes/"+p,null,null,false).statusCode());
            assertFalse(state(c,id).get("publicAvailable").asBoolean());
        } finally { pool.shutdownNow(); }
    }
    @Test void databaseRejectsCrossOwnerBindingInvalidMasksAndFalseEnableConsent() throws Exception {
        var c=account();var other=account();String id=createId(c);prepare(c,id,0,1,true,List.of());profile(c,0,true);profile(other,0,true);publish(c,id,0,1,1,1);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("UPDATE public_resume_entries SET owner_id=? WHERE experience_id=?",other.user,id));
        assertCheckRejected(()->db.update("UPDATE public_resume_entries SET field_mask=32 WHERE experience_id=?",id));
        assertCheckRejected(()->db.update("UPDATE public_resume_entry_commands SET consent_accepted=0 WHERE experience_id=?",id));
    }
    private void assertCheckRejected(Runnable mutation) {
        var error=assertThrows(org.springframework.dao.DataAccessException.class,mutation::run);
        Throwable cause=error;
        while(cause.getCause()!=null) cause=cause.getCause();
        var sql=assertInstanceOf(java.sql.SQLException.class,cause);
        assertEquals(3819,sql.getErrorCode(),"Must be MySQL CHECK rejection, not a connection or syntax error");
    }
}
