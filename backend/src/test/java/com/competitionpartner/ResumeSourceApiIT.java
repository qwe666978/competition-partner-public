package com.competitionpartner;

import com.competitionpartner.modules.resume.mapper.ResumeSourceMapper;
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
    "app.public-resumes.reads-per-minute=1000","app.test.resume-source=true"})
class ResumeSourceApiIT extends ExperienceLinkTestSupport {
    @MockitoSpyBean ResumeSourceMapper sourceSettings;
    @AfterEach void resetSourceSettings() { reset(sourceSettings); }
    record Fixture(Client owner,String id,Source source,String publicId,String originalKey,JsonNode originalReceipt) {}
    String grantPath(String id) { return path(id)+"/source-settings"; }
    String publicPath(String id) { return path(id)+"/publication"; }
    Map<String,Object> saveBody(long version,long content,boolean enabled) {
        return Map.of("expectedVersion",version,"expectedContentVersion",content,"enabled",enabled,"policyVersion","RESUME_SOURCE_V1","consentAccepted",enabled);
    }
    Map<String,Object> publishBody(long version,long content,long fields,Long sourceVersion) {
        var body=new HashMap<String,Object>(Map.of("expectedVersion",version,"expectedProfileVersion",1,"expectedContentVersion",content,
            "expectedSettingsVersion",fields,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",true));
        if(sourceVersion!=null) body.put("expectedSourceSettingsVersion",sourceVersion);
        return body;
    }
    Fixture fixture(boolean team) throws Exception {
        var c=account();String id=createId(c);var s=source(team?c:account(),"TECHNOLOGY",true);
        if(team) associate(c,id,1,s);
        else data(c.send("POST",path(id)+"/event-link",Map.of("expectedVersion",1,"action","LINK","scopeId",Long.toString(s.scope()),"expectedCompetitionRevisionId",Long.toString(s.revision())),key(),true),200);
        data(c.send("POST",path(id)+"/publication-settings",Map.of("expectedVersion",0,"expectedContentVersion",2,"enabled",true,"fields",List.of("ROLE"),"policyVersion","RESUME_PUBLICATION_V1","consentAccepted",true),key(),true),200);
        String publicId=data(c.send("POST","/me/resume-publication",Map.of("expectedVersion",0,"publicName","合成来源公开名","enabled",true,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",true),key(),true),200).get("publicId").asText();
        String originalKey=key();var receipt=data(c.send("POST",publicPath(id),publishBody(0,2,1,null),originalKey,true),200);
        return new Fixture(c,id,s,publicId,originalKey,receipt);
    }
    JsonNode page(Fixture f) throws Exception { return data(new Client().send("GET","/resumes/"+f.publicId(),null,null,false),200); }
    JsonNode grant(Fixture f,long version,boolean enabled) throws Exception { return data(f.owner().send("POST",grantPath(f.id()),saveBody(version,2,enabled),key(),true),200); }
    JsonNode publish(Fixture f,long version,long source) throws Exception { return data(f.owner().send("POST",publicPath(f.id()),publishBody(version,2,1,source),key(),true),200); }
    JsonNode settings(Fixture f) throws Exception { return data(f.owner().send("GET",grantPath(f.id()),null,null,false),200); }

    @Test void defaultOffAndSeparatePreparationNeverAutomaticallyPublishesSource() throws Exception {
        var f=fixture(true);assertEquals("DISABLED",settings(f).get("state").asText());assertEquals(0,settings(f).get("version").asInt());
        assertEquals(1,page(f).get("total").asInt());assertTrue(page(f).get("items").get(0).get("source").isNull());
        grant(f,0,true);assertEquals("READY",settings(f).get("state").asText());assertEquals(0,page(f).get("total").asInt());
        assertEquals(409,f.owner().send("POST",publicPath(f.id()),publishBody(1,2,1,null),key(),true).statusCode());
        publish(f,1,1);var source=page(f).get("items").get(0).get("source");
        assertEquals("SITE_MEMBERSHIP",source.get("sourceType").asText());
        assertEquals(Set.of("sourceType","competitionTitle"),new HashSet<>(source.propertyNames()));
        for(String field:List.of("teamId","membershipId","joinedAt","leftAt","teamName","scopeId","competitionRevisionId","reviewNote","fileId")) assertFalse(source.has(field),field);
    }
    @Test void independentEventReferenceRemainsUserClaimNotMembershipProof() throws Exception {
        var f=fixture(false);grant(f,0,true);publish(f,1,1);
        var item=page(f).get("items").get(0);assertEquals("USER_CLAIM",item.get("sourceType").asText());assertEquals("USER_CLAIM",item.get("source").get("sourceType").asText());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM team_memberships WHERE user_id=?",Integer.class,f.owner().user));
    }
    @Test void unavailableSourceHidesOnlySummaryAndPreservesPrivateHistory() throws Exception {
        var f=fixture(true);grant(f,0,true);publish(f,1,1);
        for(String state:List.of("SUSPENDED","ARCHIVED","UNPUBLISHED")) {
            db.update("UPDATE competition_scopes SET publication_status=? WHERE id=?",state,f.source().scope());
            var result=page(f);assertEquals(1,result.get("total").asInt());assertTrue(result.get("items").get(0).get("source").isNull());
            assertEquals("SOURCE_UNAVAILABLE",settings(f).get("state").asText());assertNotNull(current(f.owner(),f.id()).get("association").get("membershipId"));
        }
    }
    @Test void newerApprovedSourceIsNeverSubstitutedWithoutReassociation() throws Exception {
        var f=fixture(false);grant(f,0,true);publish(f,1,1);
        long newer=insert("INSERT INTO competition_revisions(scope_id,submitted_by,revision_no,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status) SELECT scope_id,submitted_by,2,'合成新来源标题不应自动公开','TECHNOLOGY','TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED' FROM competition_revisions WHERE id=?",f.source().revision());
        db.update("UPDATE competition_scopes SET approved_revision_id=?,current_revision_id=? WHERE id=?",newer,newer,f.source().scope());
        assertEquals(1,page(f).get("total").asInt());assertTrue(page(f).get("items").get(0).get("source").isNull());
        assertFalse(page(f).toString().contains("合成新来源标题不应自动公开"));
    }
    @Test void unreviewedOrMutatedSourceSnapshotIsHiddenInsteadOfRewritten() throws Exception {
        var f=fixture(true);grant(f,0,true);publish(f,1,1);
        db.update("UPDATE competition_revisions SET review_status='DRAFT' WHERE id=?",f.source().revision());assertTrue(page(f).get("items").get(0).get("source").isNull());
        db.update("UPDATE competition_revisions SET review_status='APPROVED',title='合成修改标题' WHERE id=?",f.source().revision());assertTrue(page(f).get("items").get(0).get("source").isNull());
    }
    @Test void permissionChangesNeedReconfirmationAndOldReceiptsNeverRestore() throws Exception {
        var f=fixture(true);String k=key();var body=saveBody(0,2,true);
        var original=data(f.owner().send("POST",grantPath(f.id()),body,k,true),200);publish(f,1,1);
        grant(f,1,false);assertEquals(0,page(f).get("total").asInt());
        assertEquals(original,data(f.owner().send("POST",grantPath(f.id()),body,k,true),200));assertEquals("DISABLED",settings(f).get("state").asText());
        assertEquals(f.originalReceipt(),data(f.owner().send("POST",publicPath(f.id()),publishBody(0,2,1,0L),f.originalKey(),true),200));assertEquals(0,page(f).get("total").asInt());
        publish(f,2,2);assertEquals(1,page(f).get("total").asInt());assertTrue(page(f).get("items").get(0).get("source").isNull());
        assertEquals(409,f.owner().send("POST",grantPath(f.id()),saveBody(0,2,false),k,true).statusCode());
    }
    @Test void newContentNeedsNewSourceConfirmationAndOldGrantStaysPrivate() throws Exception {
        var f=fixture(true);grant(f,0,true);publish(f,1,1);data(patch(f.owner(),f.id(),2,"合成新版正文",key()),200);
        assertEquals(0,page(f).get("total").asInt());assertEquals("STALE",settings(f).get("state").asText());assertTrue(settings(f).get("source").isNull());
        assertEquals(409,f.owner().send("POST",grantPath(f.id()),saveBody(1,2,true),key(),true).statusCode());
    }
    @Test void cannotAuthorizeNoAssociationOrCurrentlyHiddenSource() throws Exception {
        var c=account();String id=createId(c);
        assertEquals(409,c.send("POST",grantPath(id),saveBody(0,1,true),key(),true).statusCode());
        data(c.send("POST",grantPath(id),saveBody(0,1,false),key(),true),200);
        var f=fixture(false);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",f.source().scope());
        assertEquals(409,f.owner().send("POST",grantPath(f.id()),saveBody(0,2,true),key(),true).statusCode());assertEquals(0,settings(f).get("version").asInt());
    }
    @Test void ownerOnlyEvenForAdminCsrfAndNoForgedIdentity() throws Exception {
        var f=fixture(true);var other=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);
        data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();
        assertEquals(404,other.send("GET",grantPath(f.id()),null,null,false).statusCode());assertEquals(404,other.send("POST",grantPath(f.id()),saveBody(0,2,true),key(),true).statusCode());
        assertEquals(403,f.owner().send("POST",grantPath(f.id()),saveBody(0,2,true),key(),false).statusCode());
        assertEquals(401,new Client().send("GET",grantPath(f.id()),null,null,false).statusCode());
        assertEquals(400,f.owner().send("GET",grantPath(f.id())+"?owner=1",null,null,false).statusCode());
        var forged=new HashMap<>(saveBody(0,2,true));forged.put("ownerId",other.user);assertEquals(400,f.owner().send("POST",grantPath(f.id()),forged,key(),true).statusCode());
    }
    @Test void minorsCanCloseButCannotEnableAndDisabledSessionsStayDenied() throws Exception {
        var f=fixture(true);grant(f,0,true);db.update("UPDATE users SET age_band='TEEN' WHERE id=?",f.owner().user);
        assertEquals("AGE_RESTRICTED",settings(f).get("state").asText());assertEquals(403,f.owner().send("POST",grantPath(f.id()),saveBody(1,2,true),key(),true).statusCode());
        grant(f,1,false);assertEquals("DISABLED",settings(f).get("state").asText());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.owner().user);assertEquals(401,f.owner().send("GET",grantPath(f.id()),null,null,false).statusCode());
    }
    @Test void failedReceiptRollsBackSettingAndDoesNotHideExistingPublication() throws Exception {
        var f=fixture(true);String k=key();
        doThrow(new IllegalStateException("synthetic source receipt failure")).when(sourceSettings).remember(anyString(),anyString(),anyString(),any(),anyBoolean());
        assertEquals(500,f.owner().send("POST",grantPath(f.id()),saveBody(0,2,true),k,true).statusCode());reset(sourceSettings);
        assertEquals(0,settings(f).get("version").asInt());assertEquals(1,page(f).get("total").asInt());
        data(f.owner().send("POST",grantPath(f.id()),saveBody(0,2,true),k,true),200);assertEquals(0,page(f).get("total").asInt());
    }
    @Test void sameKeyConcurrencyCreatesOneSettingAndCommand() throws Exception {
        var f=fixture(true);var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);String k=key();
        try {
            Callable<JsonNode> request=()->{start.await();return data(f.owner().send("POST",grantPath(f.id()),saveBody(0,2,true),k,true),200);};
            var a=pool.submit(request);var b=pool.submit(request);start.countDown();assertEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
            assertEquals(1,settings(f).get("version").asInt());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM experience_source_commands WHERE experience_id=?",Integer.class,f.id()));
        } finally {pool.shutdownNow();}
    }
    @Test void sourceChangeRacingPublishCannotLeakStaleAuthorization() throws Exception {
        var f=fixture(true);grant(f,0,true);var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            var a=pool.submit(()->{start.await();return f.owner().send("POST",publicPath(f.id()),publishBody(1,2,1,1L),key(),true).statusCode();});
            var b=pool.submit(()->{start.await();return f.owner().send("POST",grantPath(f.id()),saveBody(1,2,false),key(),true).statusCode();});
            start.countDown();assertTrue(List.of(200,409).contains(a.get(20,TimeUnit.SECONDS)));assertEquals(200,b.get(20,TimeUnit.SECONDS));assertEquals(0,page(f).get("total").asInt());
        } finally {pool.shutdownNow();}
    }
    @Test void databaseRejectsWrongOwnerRevisionConsentAndNegativePublicationSourceVersion() throws Exception {
        var f=fixture(true);grant(f,0,true);publish(f,1,1);var other=account();
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("UPDATE experience_source_settings SET owner_id=? WHERE experience_id=?",other.user,f.id()));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("UPDATE experience_source_settings SET revision_no=999 WHERE experience_id=?",f.id()));
        for(String sql:List.of("UPDATE experience_source_settings SET version=0 WHERE experience_id=?",
                "UPDATE experience_source_commands SET consent_accepted=0 WHERE experience_id=?",
                "UPDATE public_resume_entries SET source_settings_version=-1 WHERE experience_id=?",
                "UPDATE public_resume_entry_commands SET source_settings_version=-1 WHERE experience_id=?")) {
            var failure=assertThrows(org.springframework.dao.DataAccessException.class,()->db.update(sql,f.id()));
            Throwable root=failure;while(root.getCause()!=null) root=root.getCause();
            assertInstanceOf(java.sql.SQLException.class,root);assertEquals(3819,((java.sql.SQLException)root).getErrorCode());
        }
        assertEquals(1,settings(f).get("version").asInt());assertEquals(1,page(f).get("total").asInt());
    }
}
