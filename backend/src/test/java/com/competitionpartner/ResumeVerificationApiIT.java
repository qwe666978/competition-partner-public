package com.competitionpartner;
import com.competitionpartner.modules.resume.mapper.ResumeVerificationMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000","app.public-resumes.reads-per-minute=1000","app.test.resume-verification=true"})
class ResumeVerificationApiIT extends EvidenceReviewTestSupport {
    @MockitoSpyBean ResumeVerificationMapper verification;
    @AfterEach void resetVerification(){reset(verification);}
    record Fixture(Client owner,String id,String request,String publicId,String legacyKey,JsonNode legacyReceipt){}
    String settings(String id){return "/me/experiences/"+id+"/verification-settings";}
    String publication(String id){return "/me/experiences/"+id+"/publication";}
    Map<String,Object> grant(long version,long content,boolean enabled){return Map.of("expectedVersion",version,"expectedContentVersion",content,"enabled",enabled,"policyVersion","RESUME_VERIFICATION_V1","consentAccepted",enabled);}
    Map<String,Object> publish(long entry,Long verified){var b=new HashMap<String,Object>(Map.of("expectedVersion",entry,"expectedProfileVersion",1,"expectedContentVersion",1,"expectedSettingsVersion",1,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",true));if(verified!=null)b.put("expectedVerificationSettingsVersion",verified);return b;}
    String reviewed(Client o,String id,String decision)throws Exception{
        String r=submit(o,id,1,null,List.of(file(o,id,1,null)),key()).get("requestId").asText();
        var a=account();db.update("INSERT INTO user_roles VALUES(?,'MODERATOR')",a.user);
        data(a.send("POST","/auth/login",Map.of("email",a.email,"password",password),null,true),200);a.token();
        String task="/admin/evidence-review-tasks/"+r;
        data(a.send("POST",task+"/claim",Map.of("expectedRequestVersion",1),key(),true),200);
        data(a.send("POST",task+"/decision",Map.of("expectedRequestVersion",2,"decision",decision,"note","合成私有审核说明不应公开"),key(),true),200);
        return r;
    }
    Fixture fixture()throws Exception{
        var o=account();String id=createId(o),r=reviewed(o,id,"APPROVED");
        data(o.send("POST","/me/experiences/"+id+"/publication-settings",Map.of("expectedVersion",0,"expectedContentVersion",1,"enabled",true,"fields",List.of("ROLE"),"policyVersion","RESUME_PUBLICATION_V1","consentAccepted",true),key(),true),200);
        var profile=data(o.send("POST","/me/resume-publication",Map.of("expectedVersion",0,"publicName","合成核验公开名","enabled",true,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",true),key(),true),200);
        String k=key();var receipt=data(o.send("POST",publication(id),publish(0,null),k,true),200);
        return new Fixture(o,id,r,profile.get("publicId").asText(),k,receipt);
    }
    JsonNode page(Fixture f)throws Exception{return data(new Client().send("GET","/resumes/"+f.publicId(),null,null,false),200);}
    JsonNode save(Fixture f,long version,boolean enabled)throws Exception{return data(f.owner().send("POST",settings(f.id()),grant(version,1,enabled),key(),true),200);}
    JsonNode read(Fixture f)throws Exception{return data(f.owner().send("GET",settings(f.id()),null,null,false),200);}
    void publish(Fixture f,long version,long verified)throws Exception{data(f.owner().send("POST",publication(f.id()),publish(version,verified),key(),true),200);}

    @Test void defaultOffPreparationAndExplicitPublicationHaveMinimalIndependentProjection()throws Exception{
        var f=fixture();assertEquals("DISABLED",read(f).get("state").asText());assertTrue(page(f).get("items").get(0).get("verification").isNull());
        save(f,0,true);assertEquals(0,page(f).get("total").asInt());assertEquals("READY",read(f).get("state").asText());
        assertEquals(409,f.owner().send("POST",publication(f.id()),publish(1,null),key(),true).statusCode());publish(f,1,1);
        var item=page(f).get("items").get(0);var v=item.get("verification");assertEquals("USER_CLAIM",item.get("sourceType").asText());
        assertEquals("MATERIAL_REVIEW",v.get("sourceType").asText());assertEquals("本版本所选材料经平台审核",v.get("statement").asText());
        assertEquals(Set.of("sourceType","statement"),new HashSet<>(v.propertyNames()));
        for(String secret:List.of(f.request(),"合成私有审核说明不应公开","fileId","reviewerId","reviewedAt","requestId"))assertFalse(page(f).toString().contains(secret));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM experience_source_settings WHERE experience_id=?",Integer.class,f.id()));
    }
    @Test void missingAndRejectedApprovalCannotEnableButCanClose()throws Exception{
        var o=account();String id=createId(o);assertEquals(409,o.send("POST",settings(id),grant(0,1,true),key(),true).statusCode());
        reviewed(o,id,"REJECTED");assertEquals(409,o.send("POST",settings(id),grant(0,1,true),key(),true).statusCode());data(o.send("POST",settings(id),grant(0,1,false),key(),true),200);
    }
    @Test void pendingReviewDoesNotCountAsApproved()throws Exception{
        var o=account();String id=createId(o);submit(o,id,1,null,List.of(file(o,id,1,null)),key());assertEquals(409,o.send("POST",settings(id),grant(0,1,true),key(),true).statusCode());
    }
    @Test void awardOnlyApprovalNeverAuthorizesWholeExperience()throws Exception{
        var o=account();String id=createId(o);
        String award=data(o.send("POST","/me/experiences/"+id+"/awards",Map.of("expectedVersion",1,"name","合成奖项","levelText",""),key(),true),200).get("awards").get(0).get("awardId").asText();
        String r=submit(o,id,2,award,List.of(file(o,id,2,award)),key()).get("requestId").asText();var a=account();db.update("INSERT INTO user_roles VALUES(?,'MODERATOR')",a.user);
        data(a.send("POST","/auth/login",Map.of("email",a.email,"password",password),null,true),200);a.token();String task="/admin/evidence-review-tasks/"+r;
        data(a.send("POST",task+"/claim",Map.of("expectedRequestVersion",1),key(),true),200);data(a.send("POST",task+"/decision",Map.of("expectedRequestVersion",2,"decision","APPROVED","note","合成奖项材料审核"),key(),true),200);
        assertEquals(409,o.send("POST",settings(id),grant(0,2,true),key(),true).statusCode());
    }
    @Test void databaseEnforcesOwnerRevisionRequestAndConsentConstraints()throws Exception{
        var f=fixture();save(f,0,true);var other=account();
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("UPDATE experience_verification_settings SET owner_id=? WHERE experience_id=?",other.user,f.id()));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("UPDATE experience_verification_settings SET request_id=? WHERE experience_id=?",UUID.randomUUID().toString(),f.id()));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("UPDATE experience_verification_settings SET revision_no=999 WHERE experience_id=?",f.id()));
        for(String sql:List.of("UPDATE experience_verification_settings SET request_id=NULL WHERE experience_id=?","UPDATE experience_verification_commands SET consent_accepted=0 WHERE experience_id=?","UPDATE public_resume_entries SET verification_settings_version=-1 WHERE experience_id=?")){
            var failure=assertThrows(org.springframework.dao.DataAccessException.class,()->db.update(sql,f.id()));Throwable root=failure;while(root.getCause()!=null)root=root.getCause();assertInstanceOf(java.sql.SQLException.class,root);assertEquals(3819,((java.sql.SQLException)root).getErrorCode());
        }
    }
    @Test void invalidBoundConclusionHidesOnlySummaryAndDoesNotFollowAnotherRecord()throws Exception{
        var f=fixture();save(f,0,true);publish(f,1,1);
        db.update("DELETE FROM notifications WHERE evidence_review_id=?",f.request());
        db.update("DELETE FROM evidence_decision_commands WHERE request_id=?",f.request());db.update("DELETE FROM evidence_review_decisions WHERE request_id=?",f.request());
        db.update("UPDATE evidence_review_requests SET status='REJECTED' WHERE id=?",f.request());
        assertNotEquals(f.request(),reviewed(f.owner(),f.id(),"APPROVED"));
        assertEquals(1,page(f).get("total").asInt());assertTrue(page(f).get("items").get(0).get("verification").isNull());assertNotEquals("READY",read(f).get("state").asText());
        assertEquals(f.request(),db.queryForObject("SELECT request_id FROM experience_verification_settings WHERE experience_id=?",String.class,f.id()));
    }
    @Test void contentRevisionInvalidatesGrantWithoutInheritingApproval()throws Exception{
        var f=fixture();save(f,0,true);publish(f,1,1);data(patch(f.owner(),f.id(),1,"合成新内容",key()),200);
        assertEquals(0,page(f).get("total").asInt());assertEquals("STALE",read(f).get("state").asText());assertEquals(409,f.owner().send("POST",settings(f.id()),grant(1,2,true),key(),true).statusCode());
    }
    @Test void oldConsentAndPublicationReceiptsNeverRestoreAfterClosing()throws Exception{
        var f=fixture();String k=key();var body=grant(0,1,true);var receipt=data(f.owner().send("POST",settings(f.id()),body,k,true),200);publish(f,1,1);save(f,1,false);
        assertEquals(receipt,data(f.owner().send("POST",settings(f.id()),body,k,true),200));assertEquals("DISABLED",read(f).get("state").asText());
        assertEquals(f.legacyReceipt(),data(f.owner().send("POST",publication(f.id()),publish(0,0L),f.legacyKey(),true),200));assertEquals(0,page(f).get("total").asInt());
        publish(f,2,2);assertTrue(page(f).get("items").get(0).get("verification").isNull());assertEquals(409,f.owner().send("POST",settings(f.id()),grant(0,1,false),k,true).statusCode());
    }
    @Test void ownerOnlyCsrfUnknownFieldsAndAgeBoundaries()throws Exception{
        var f=fixture();var other=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);
        data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();
        assertEquals(404,other.send("GET",settings(f.id()),null,null,false).statusCode());assertEquals(404,other.send("POST",settings(f.id()),grant(0,1,true),key(),true).statusCode());
        assertEquals(403,f.owner().send("POST",settings(f.id()),grant(0,1,true),key(),false).statusCode());assertEquals(401,new Client().send("GET",settings(f.id()),null,null,false).statusCode());
        assertEquals(400,f.owner().send("GET",settings(f.id())+"?owner=1",null,null,false).statusCode());var forged=new HashMap<>(grant(0,1,true));forged.put("requestId",f.request());assertEquals(400,f.owner().send("POST",settings(f.id()),forged,key(),true).statusCode());
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",f.owner().user);assertEquals(403,f.owner().send("POST",settings(f.id()),grant(0,1,true),key(),true).statusCode());save(f,0,false);
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.owner().user);assertEquals(401,f.owner().send("GET",settings(f.id()),null,null,false).statusCode());
    }
    @Test void receiptFailureRollsBackGrantAndPublicationAvailability()throws Exception{
        var f=fixture();doThrow(new IllegalStateException("synthetic verification receipt failure")).when(verification).remember(anyString(),anyString(),anyString(),any(),anyBoolean());
        assertEquals(500,f.owner().send("POST",settings(f.id()),grant(0,1,true),key(),true).statusCode());reset(verification);assertEquals(0,read(f).get("version").asInt());assertEquals(1,page(f).get("total").asInt());
    }
    @Test void sameKeyConcurrencyStoresOneConsentAndCloseRacingPublishCannotLeak()throws Exception{
        var f=fixture();String k=key();var pool=Executors.newFixedThreadPool(2);
        try{var gate=new CountDownLatch(1);Callable<JsonNode> c=()->{gate.await();return data(f.owner().send("POST",settings(f.id()),grant(0,1,true),k,true),200);};var a=pool.submit(c);var b=pool.submit(c);gate.countDown();assertEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM experience_verification_commands WHERE experience_id=?",Integer.class,f.id()));
            var start=new CountDownLatch(1);var p=pool.submit(()->{start.await();return f.owner().send("POST",publication(f.id()),publish(1,1L),key(),true).statusCode();});var q=pool.submit(()->{start.await();return f.owner().send("POST",settings(f.id()),grant(1,1,false),key(),true).statusCode();});start.countDown();assertTrue(List.of(200,409).contains(p.get(20,TimeUnit.SECONDS)));assertEquals(200,q.get(20,TimeUnit.SECONDS));assertEquals(0,page(f).get("total").asInt());
        }finally{pool.shutdownNow();}
    }
}
