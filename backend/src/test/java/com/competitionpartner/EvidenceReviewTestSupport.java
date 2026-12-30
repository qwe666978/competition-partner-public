package com.competitionpartner;
import com.competitionpartner.modules.resume.mapper.EvidenceReviewMapper;
import com.competitionpartner.modules.resume.service.PrivateEvidenceStore;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
abstract class EvidenceReviewTestSupport extends ExperienceApiSupport {
    static final Path ROOT;
    static{try{ROOT=Files.createTempDirectory("cp-evidence-review-it-").toRealPath();}catch(IOException e){throw new ExceptionInInitializerError(e);}}
    @DynamicPropertySource static void storage(DynamicPropertyRegistry r){r.add("app.evidence.local-root",ROOT::toString);}
    @Autowired PrivateEvidenceStore store;
    @MockitoSpyBean EvidenceReviewMapper reviews;
    @AfterEach void reviewCleanup()throws Exception{
        reset(reviews);
        for(long u:users){cleanupPublicationData(u);
            db.update("DELETE FROM notifications WHERE recipient_id=? AND evidence_review_id IS NOT NULL",u);
            db.update("DELETE FROM evidence_decision_commands WHERE actor_id=? OR request_id IN (SELECT id FROM evidence_review_requests WHERE owner_id=?)",u,u);
            db.update("DELETE d FROM evidence_review_decisions d JOIN evidence_review_requests r ON r.id=d.request_id WHERE r.owner_id=?",u);
        }
        for(long u:users){db.update("DELETE FROM evidence_review_access_audit WHERE actor_id=? OR request_id IN (SELECT id FROM evidence_review_requests WHERE owner_id=?)",u,u);db.update("DELETE FROM evidence_reviewer_commands WHERE actor_id=? OR request_id IN (SELECT id FROM evidence_review_requests WHERE owner_id=?)",u,u);db.update("DELETE FROM evidence_review_commands WHERE actor_id=?",u);db.update("DELETE f FROM evidence_review_files f JOIN evidence_review_requests r ON r.id=f.request_id WHERE r.owner_id=?",u);db.update("DELETE FROM evidence_review_requests WHERE owner_id=?",u);var ids=db.queryForList("SELECT id FROM experience_evidence WHERE owner_id=?",String.class,u);db.update("DELETE FROM experience_evidence WHERE owner_id=?",u);for(String id:ids)Files.deleteIfExists(ROOT.resolve(id+".bin"));}
    }
    @AfterAll static void folder()throws Exception{try(var all=Files.list(ROOT)){for(var p:all.toList())Files.deleteIfExists(p);}Files.deleteIfExists(ROOT);}
    String root(String id,long version){return "/me/experiences/"+id+"/revisions/"+version+"/evidence-reviews";}
    // Synthetic immutable file rows are fixtures; upload parsing remains covered by EvidenceApiIT.
    String file(Client c,String id,long v,String award)throws Exception{
        String fid=UUID.randomUUID().toString();byte[] bytes=EvidenceContentTest.image("png");store.write(fid,bytes);
        db.update("INSERT INTO experience_evidence(id,experience_id,revision_no,owner_id,award_id,media_type,byte_size,sha256,request_key,request_hash,created_at) VALUES(?,?,?,?,?,'image/png',?,?,?,REPEAT('a',64),UTC_TIMESTAMP(6))",fid,id,v,c.user,award,bytes.length,PrivateEvidenceStore.digest(bytes),key());return fid;
    }
    Map<String,Object> body(String award,List<String> files){var m=new LinkedHashMap<String,Object>();m.put("awardId",award);m.put("policyVersion","EVIDENCE_REVIEW_V1");m.put("fileIds",files);m.put("consentAccepted",true);return m;}
    JsonNode submit(Client c,String id,long v,String award,List<String> files,String k)throws Exception{return data(c.send("POST",root(id,v),body(award,files),k,true),200);}
    JsonNode detail(Client c,String id,long v,String r)throws Exception{return data(c.send("GET",root(id,v)+"/"+r,null,null,false),200);}
    JsonNode withdraw(Client c,String id,long v,String r,String k)throws Exception{return data(c.send("POST",root(id,v)+"/"+r+"/withdraw",Map.of("expectedRequestVersion",1),k,true),200);}
}
