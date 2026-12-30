package com.competitionpartner;
import com.competitionpartner.modules.resume.mapper.EvidenceMapper;
import com.competitionpartner.modules.resume.service.PrivateEvidenceStore;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000"})
class EvidenceApiIT extends ExperienceApiSupport {
    static final Path ROOT;
    static {try{ROOT=Files.createTempDirectory("cp-evidence-it-").toRealPath();}catch(IOException e){throw new ExceptionInInitializerError(e);}}
    @DynamicPropertySource static void storage(DynamicPropertyRegistry r){r.add("app.evidence.local-root",ROOT::toString);}
    @MockitoSpyBean EvidenceMapper files;
    @Autowired PrivateEvidenceStore store;
    @AfterEach void evidenceCleanup()throws Exception{
        reset(files);
        for(long u:users){var ids=db.queryForList("SELECT id FROM experience_evidence WHERE owner_id=?",String.class,u);db.update("DELETE FROM experience_evidence WHERE owner_id=?",u);for(String id:ids)Files.deleteIfExists(ROOT.resolve(id+".bin"));}
    }
    @AfterAll static void folder()throws Exception{try(var all=Files.list(ROOT)){for(var p:all.toList())Files.deleteIfExists(p);}Files.deleteIfExists(ROOT);}
    String root(String id,long version){return "/me/experiences/"+id+"/revisions/"+version+"/evidence";}
    HttpResponse<String> upload(Client c,String path,byte[] bytes,String mime,String metadata,String k,boolean csrf)throws Exception{
        String boundary="test-"+UUID.randomUUID();var out=new ByteArrayOutputStream();
        out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"metadata\"\r\nContent-Type: application/json\r\n\r\n"+metadata+"\r\n--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"../../synthetic.html\"\r\nContent-Type: "+mime+"\r\n\r\n").getBytes(StandardCharsets.UTF_8));out.write(bytes);out.write(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.US_ASCII));
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(java.time.Duration.ofSeconds(30)).header("Content-Type","multipart/form-data; boundary="+boundary).header("Idempotency-Key",k);
        if(csrf)b.header("X-CSRF-TOKEN",c.csrf);
        return c.http.send(b.POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),HttpResponse.BodyHandlers.ofString());
    }
    JsonNode add(Client c,String id,long version,String k)throws Exception{return data(upload(c,root(id,version),EvidenceContentTest.image("png"),"image/png","{}",k,true),200);}
    long count()throws Exception{try(var entries=Files.list(ROOT)){return entries.count();}}
    @Test void ownUploadListDownloadExactBytesAndNoAutomaticRevisionCopy()throws Exception{
        var c=account();String id=createId(c);var f=add(c,id,1,key());assertEquals(1,data(c.send("GET",root(id,1),null,null,false),200).get("files").size());assertFalse(f.has("sha256"));assertFalse(f.has("requestHash"));
        var response=c.http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+root(id,1)+"/"+f.get("id").asText()+"/download")).GET().build(),HttpResponse.BodyHandlers.ofByteArray());assertEquals(200,response.statusCode());assertArrayEquals(EvidenceContentTest.image("png"),response.body());assertTrue(response.headers().firstValue("Content-Disposition").orElseThrow().startsWith("attachment; filename=\"evidence-"));assertEquals("nosniff",response.headers().firstValue("X-Content-Type-Options").orElseThrow());assertTrue(response.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        data(patch(c,id,1,"合成新版本",key()),200);assertEquals(0,data(c.send("GET",root(id,2),null,null,false),200).get("files").size());assertEquals(1,data(c.send("GET",root(id,1),null,null,false),200).get("files").size());assertEquals(2,history(c,id).get("total").asInt());
    }
    @Test void permissionsCsrfGuestAdminAndDisabledAccount()throws Exception{
        var c=account();var other=account();String id=createId(c);var f=add(c,id,1,key());String path=root(id,1),download=path+"/"+f.get("id").asText()+"/download";
        assertEquals(404,other.send("GET",path,null,null,false).statusCode());assertEquals(404,other.send("GET",download,null,null,false).statusCode());assertEquals(404,upload(other,path,EvidenceContentTest.image("png"),"image/png","{}",key(),true).statusCode());assertEquals(403,upload(c,path,EvidenceContentTest.image("png"),"image/png","{}",key(),false).statusCode());var guest=new Client();guest.token();assertEquals(401,guest.send("GET",download,null,null,false).statusCode());
        db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();assertEquals(404,other.send("GET",download,null,null,false).statusCode());db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.send("GET",download,null,null,false).statusCode());
    }
    @Test void strictMultipartContentLimitsAndMissingTargets()throws Exception{
        var c=account();String id=createId(c),path=root(id,1);long before=count();
        for(String meta:List.of("{\"ownerId\":1}","{\"awardId\":\"bad\"}","{\"awardId\":\""+UUID.randomUUID()+"\"}")){int expected=meta.contains("bad")||meta.contains("ownerId")?400:404;assertEquals(expected,upload(c,path,EvidenceContentTest.image("png"),"image/png",meta,key(),true).statusCode());}
        assertEquals(400,upload(c,path,"%PDF-fake".getBytes(),"application/pdf","{}",key(),true).statusCode());assertEquals(400,upload(c,path,EvidenceContentTest.image("png"),"image/jpeg","{}",key(),true).statusCode());assertEquals(413,upload(c,path,new byte[10485761],"image/png","{}",key(),true).statusCode());assertEquals(400,upload(c,path+"?owner=1",EvidenceContentTest.image("png"),"image/png","{}",key(),true).statusCode());assertEquals(404,upload(c,root(id,999),EvidenceContentTest.image("png"),"image/png","{}",key(),true).statusCode());
        assertEquals(400,upload(c,path,EvidenceContentTest.image("png"),"image/png","{}","",true).statusCode());assertEquals(400,upload(c,path,EvidenceContentTest.pdf(true),"application/pdf","{}",key(),true).statusCode());assertEquals(400,upload(c,path,new byte[0],"image/png","{}",key(),true).statusCode());assertEquals(before,count());
    }
    @Test void bindsAwardWithinExplicitHistoricalVersion()throws Exception{
        var c=account();String id=createId(c);var a=data(c.send("POST","/me/experiences/"+id+"/awards",Map.of("expectedVersion",1,"name","合成奖项","levelText",""),key(),true),200).get("awards").get(0).get("awardId").asText();
        assertEquals(404,upload(c,root(id,1),EvidenceContentTest.image("png"),"image/png","{\"awardId\":\""+a+"\"}",key(),true).statusCode());
        var f=data(upload(c,root(id,2),EvidenceContentTest.pdf(false),"application/pdf","{\"awardId\":\""+a+"\"}",key(),true),200);assertEquals(a,f.get("awardId").asText());
        data(c.send("POST","/me/experiences/"+id+"/awards/"+a+"/remove",Map.of("expectedVersion",2),key(),true),200);assertEquals(1,data(c.send("GET",root(id,2),null,null,false),200).get("files").size());assertEquals(0,data(c.send("GET",root(id,3),null,null,false),200).get("files").size());
    }
    @Test void idempotencyReplayAndLastSlotConcurrency()throws Exception{
        var c=account();String id=createId(c),k=key();var first=add(c,id,1,k);assertEquals(first,add(c,id,1,k));assertEquals(409,upload(c,root(id,1),EvidenceContentTest.image("jpg"),"image/jpeg","{}",k,true).statusCode());
        for(int i=0;i<3;i++)add(c,id,1,key());
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);try{
          var a=pool.submit(()->{start.await();return upload(c,root(id,1),EvidenceContentTest.image("png"),"image/png","{}",key(),true).statusCode();});var b=pool.submit(()->{start.await();return upload(c,root(id,1),EvidenceContentTest.image("png"),"image/png","{}",key(),true).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);
        }finally{pool.shutdownNow();}assertEquals(5,data(c.send("GET",root(id,1),null,null,false),200).get("files").size());assertEquals(first,add(c,id,1,k));
    }
    @Test void sameKeyConcurrentCreatesOneObjectAndRollbackCleansNewFile()throws Exception{
        var c=account();String id=createId(c),k=key();long baseline=count();var pool=Executors.newFixedThreadPool(2);try{var a=pool.submit(()->add(c,id,1,k));var b=pool.submit(()->add(c,id,1,k));assertEquals(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));}finally{pool.shutdownNow();}assertEquals(baseline+1,count());
        doThrow(new IllegalStateException("synthetic failure")).when(files).insert(anyLong(),anyString(),any());String failedKey=key();assertEquals(500,upload(c,root(id,1),EvidenceContentTest.image("png"),"image/png","{}",failedKey,true).statusCode());assertEquals(baseline+1,count());reset(files);add(c,id,1,failedKey);assertEquals(baseline+2,count());
    }
    @Test void missingOrTamperedStorageFailsClosedWithoutPathExposure()throws Exception{
        var c=account();String id=createId(c);var f=add(c,id,1,key());String fid=f.get("id").asText();Files.write(ROOT.resolve(fid+".bin"),new byte[]{1});var r=c.send("GET",root(id,1)+"/"+fid+"/download",null,null,false);assertEquals(500,r.statusCode());assertFalse(r.body().contains(ROOT.toString()));
    }
}
