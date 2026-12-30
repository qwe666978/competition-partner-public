package com.competitionpartner;
import com.competitionpartner.modules.resume.mapper.AwardVerificationMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000","app.public-resumes.reads-per-minute=1000","app.test.award-verification=true"})
class AwardVerificationApiIT extends EvidenceReviewTestSupport {
    @MockitoSpyBean AwardVerificationMapper grants;
    @AfterEach void resetGrants(){reset(grants);}
    record Fixture(Client owner,String id,String a,String b,String review,String publicId,String oldKey,JsonNode oldReceipt){}
    String settings(String id){return "/me/experiences/"+id+"/award-verification-settings";}
    String pub(String id){return "/me/experiences/"+id+"/publication";}
    String add(Client o,String id,long version,String name)throws Exception{return data(o.send("POST","/me/experiences/"+id+"/awards",Map.of("expectedVersion",version,"name",name,"levelText","自述非官方"),key(),true),200).get("awards").get((int)version-1).get("awardId").asText();}
    String approve(Client o,String id,long version,String award,String decision)throws Exception{
        String r=submit(o,id,version,award,List.of(file(o,id,version,award)),key()).get("requestId").asText();var a=account();db.update("INSERT INTO user_roles VALUES(?,'MODERATOR')",a.user);data(a.send("POST","/auth/login",Map.of("email",a.email,"password",password),null,true),200);a.token();String t="/admin/evidence-review-tasks/"+r;
        data(a.send("POST",t+"/claim",Map.of("expectedRequestVersion",1),key(),true),200);data(a.send("POST",t+"/decision",Map.of("expectedRequestVersion",2,"decision",decision,"note","合成私有奖项材料说明"),key(),true),200);return r;
    }
    Map<String,Object> selection(long v,long content,List<String> ids){return Map.of("expectedVersion",v,"expectedContentVersion",content,"awardIds",ids,"policyVersion","AWARD_VERIFICATION_V1","consentAccepted",!ids.isEmpty());}
    Map<String,Object> publication(long v,long fields,Long awards){var b=new HashMap<String,Object>(Map.of("expectedVersion",v,"expectedProfileVersion",1,"expectedContentVersion",3,"expectedSettingsVersion",fields,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",true));if(awards!=null)b.put("expectedAwardVerificationSettingsVersion",awards);return b;}
    void fields(Fixture f,long version,boolean show)throws Exception{data(f.owner().send("POST","/me/experiences/"+f.id()+"/publication-settings",Map.of("expectedVersion",version,"expectedContentVersion",3,"enabled",true,"fields",show?List.of("AWARDS"):List.of(),"policyVersion","RESUME_PUBLICATION_V1","consentAccepted",true),key(),true),200);}
    Fixture fixture()throws Exception{
        var o=account();String id=createId(o),a=add(o,id,1,"合成奖项A"),b=add(o,id,2,"合成奖项B"),r=approve(o,id,3,a,"APPROVED");
        String publicId=data(o.send("POST","/me/resume-publication",Map.of("expectedVersion",0,"publicName","合成逐项核验","enabled",true,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",true),key(),true),200).get("publicId").asText();
        var f=new Fixture(o,id,a,b,r,publicId,key(),null);fields(f,0,true);var receipt=data(o.send("POST",pub(id),publication(0,1,null),f.oldKey(),true),200);return new Fixture(o,id,a,b,r,publicId,f.oldKey(),receipt);
    }
    JsonNode read(Fixture f)throws Exception{return data(f.owner().send("GET",settings(f.id()),null,null,false),200);}
    JsonNode page(Fixture f)throws Exception{return data(new Client().send("GET","/resumes/"+f.publicId(),null,null,false),200);}
    JsonNode save(Fixture f,long v,List<String> ids)throws Exception{return data(f.owner().send("POST",settings(f.id()),selection(v,3,ids),key(),true),200);}
    void publish(Fixture f,long v,long field,long awards)throws Exception{data(f.owner().send("POST",pub(f.id()),publication(v,field,awards),key(),true),200);}
    @Test void independentPerAwardPreparationNeverPublishesAndExposesOnlyMinimalNestedSummary()throws Exception{
        var f=fixture();assertEquals("DISABLED",read(f).get("state").asText());assertTrue(page(f).get("items").get(0).get("awards").get(0).get("verification").isNull());save(f,0,List.of(f.a()));assertEquals(0,page(f).get("total").asInt());assertEquals("READY",read(f).get("state").asText());
        assertEquals(409,f.owner().send("POST",pub(f.id()),publication(1,1,null),key(),true).statusCode());publish(f,1,1,1);
        var item=page(f).get("items").get(0);var awards=item.get("awards");assertEquals(2,awards.size());assertTrue(awards.get(1).get("verification").isNull());var v=awards.get(0).get("verification");assertEquals("MATERIAL_REVIEW",v.get("sourceType").asText());assertEquals("本版本该奖项所选材料经平台审核",v.get("statement").asText());assertEquals(Set.of("sourceType","statement"),new HashSet<>(v.propertyNames()));assertEquals("USER_CLAIM",awards.get(0).get("sourceType").asText());assertTrue(item.get("verification").isNull());
        for(String s:List.of(f.a(),f.b(),f.review(),"合成私有奖项材料说明","requestId","fileId","reviewedAt","reviewerId"))assertFalse(item.toString().contains(s));
    }
    @Test void awardsFieldOffSuppressesEveryAwardSummaryWithoutAffectingSelfClaim()throws Exception{
        var f=fixture();save(f,0,List.of(f.a()));fields(f,1,false);publish(f,1,2,1);var item=page(f).get("items").get(0);assertTrue(item.get("awards").isEmpty());assertNotNull(item.get("title"));
    }
    @Test void wholeExperienceOrOtherAwardApprovalCannotBeSubstituted()throws Exception{
        var f=fixture();approve(f.owner(),f.id(),3,null,"APPROVED");assertEquals(409,f.owner().send("POST",settings(f.id()),selection(0,3,List.of(f.b())),key(),true).statusCode());
        assertEquals(409,f.owner().send("POST",settings(f.id()),selection(0,3,List.of(f.a(),f.b())),key(),true).statusCode());assertEquals(0,read(f).get("version").asInt());approve(f.owner(),f.id(),3,f.b(),"REJECTED");assertEquals(409,f.owner().send("POST",settings(f.id()),selection(0,3,List.of(f.b())),key(),true).statusCode());
    }
    @Test void invalidatedExactRecordHidesOnlyThatSummaryAndNeverFollowsReplacement()throws Exception{
        var f=fixture();approve(f.owner(),f.id(),3,f.b(),"APPROVED");save(f,0,List.of(f.a(),f.b()));publish(f,1,1,1);
        db.update("DELETE FROM notifications WHERE evidence_review_id=?",f.review());db.update("DELETE FROM evidence_decision_commands WHERE request_id=?",f.review());db.update("DELETE FROM evidence_review_decisions WHERE request_id=?",f.review());db.update("UPDATE evidence_review_requests SET status='REJECTED' WHERE id=?",f.review());approve(f.owner(),f.id(),3,f.a(),"APPROVED");
        var awards=page(f).get("items").get(0).get("awards");assertEquals(1,page(f).get("total").asInt());assertTrue(awards.get(0).get("verification").isNull());assertFalse(awards.get(1).get("verification").isNull());assertEquals(f.review(),db.queryForObject("SELECT request_id FROM experience_award_verification_items WHERE experience_id=? AND award_id=?",String.class,f.id(),f.a()));
    }
    @Test void contentRevisionCannotInheritOldAwardApprovalOrSelection()throws Exception{
        var f=fixture();save(f,0,List.of(f.a()));publish(f,1,1,1);data(patch(f.owner(),f.id(),3,"合成新版本",key()),200);assertEquals(0,page(f).get("total").asInt());assertEquals("STALE",read(f).get("state").asText());assertEquals(409,f.owner().send("POST",settings(f.id()),selection(1,4,List.of(f.a())),key(),true).statusCode());
    }
    @Test void originalReceiptsCannotRestoreClearedSelectionOrPublication()throws Exception{
        var f=fixture();String k=key();var body=selection(0,3,List.of(f.a()));var receipt=data(f.owner().send("POST",settings(f.id()),body,k,true),200);publish(f,1,1,1);save(f,1,List.of());assertEquals(receipt,data(f.owner().send("POST",settings(f.id()),body,k,true),200));assertEquals("DISABLED",read(f).get("state").asText());assertEquals(f.oldReceipt(),data(f.owner().send("POST",pub(f.id()),publication(0,1,0L),f.oldKey(),true),200));assertEquals(0,page(f).get("total").asInt());publish(f,2,1,2);assertTrue(page(f).get("items").get(0).get("awards").get(0).get("verification").isNull());assertEquals(409,f.owner().send("POST",settings(f.id()),selection(0,3,List.of()),k,true).statusCode());
    }
    @Test void ownerAdminCsrfIdentityAndAgeBoundariesAreEnforced()throws Exception{
        var f=fixture();var other=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();
        assertEquals(404,other.send("GET",settings(f.id()),null,null,false).statusCode());assertEquals(404,other.send("POST",settings(f.id()),selection(0,3,List.of(f.a())),key(),true).statusCode());assertEquals(403,f.owner().send("POST",settings(f.id()),selection(0,3,List.of(f.a())),key(),false).statusCode());assertEquals(401,new Client().send("GET",settings(f.id()),null,null,false).statusCode());
        var forged=new HashMap<>(selection(0,3,List.of(f.a())));forged.put("requestId",f.review());assertEquals(400,f.owner().send("POST",settings(f.id()),forged,key(),true).statusCode());assertEquals(400,f.owner().send("GET",settings(f.id())+"?owner=1",null,null,false).statusCode());db.update("UPDATE users SET age_band='TEEN' WHERE id=?",f.owner().user);assertEquals(403,f.owner().send("POST",settings(f.id()),selection(0,3,List.of(f.a())),key(),true).statusCode());save(f,0,List.of());db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.owner().user);assertEquals(401,f.owner().send("GET",settings(f.id()),null,null,false).statusCode());
    }
    @Test void failedHistoryWriteRollsBackClearingAndNewSelection()throws Exception{
        var f=fixture();save(f,0,List.of(f.a()));publish(f,1,1,1);doThrow(new IllegalStateException("synthetic award consent failure")).when(grants).remember(anyString(),anyString(),anyString(),any(),anyBoolean());assertEquals(500,f.owner().send("POST",settings(f.id()),selection(1,3,List.of()),key(),true).statusCode());reset(grants);assertEquals(1,read(f).get("version").asInt());assertFalse(page(f).get("items").get(0).get("awards").get(0).get("verification").isNull());
    }
    @Test void simultaneousSameKeyAndPublishClearRaceRemainConsistent()throws Exception{
        var f=fixture();String k=key();var pool=Executors.newFixedThreadPool(2);try{var gate=new CountDownLatch(1);Callable<JsonNode> task=()->{gate.await();return data(f.owner().send("POST",settings(f.id()),selection(0,3,List.of(f.a())),k,true),200);};var a=pool.submit(task);var b=pool.submit(task);gate.countDown();assertEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));assertEquals(1,read(f).get("version").asInt());var start=new CountDownLatch(1);var p=pool.submit(()->{start.await();return f.owner().send("POST",pub(f.id()),publication(1,1,1L),key(),true).statusCode();});var q=pool.submit(()->{start.await();return f.owner().send("POST",settings(f.id()),selection(1,3,List.of()),key(),true).statusCode();});start.countDown();assertTrue(List.of(200,409).contains(p.get(20,TimeUnit.SECONDS)));assertEquals(200,q.get(20,TimeUnit.SECONDS));assertEquals(0,page(f).get("total").asInt());}finally{pool.shutdownNow();}
    }
    @Test void databaseRejectsMismatchedAwardReviewOwnerAndConsent()throws Exception{
        var f=fixture();save(f,0,List.of(f.a()));var other=account();assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("UPDATE experience_award_verification_settings SET owner_id=? WHERE experience_id=?",other.user,f.id()));assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("UPDATE experience_award_verification_items SET award_id=? WHERE experience_id=?",f.b(),f.id()));
        for(String sql:List.of("UPDATE experience_award_verification_commands SET consent_accepted=0 WHERE experience_id=?","UPDATE public_resume_entries SET award_verification_settings_version=-1 WHERE experience_id=?")){var e=assertThrows(org.springframework.dao.DataAccessException.class,()->db.update(sql,f.id()));Throwable root=e;while(root.getCause()!=null)root=root.getCause();assertInstanceOf(java.sql.SQLException.class,root);assertEquals(3819,((java.sql.SQLException)root).getErrorCode());}
    }
}
