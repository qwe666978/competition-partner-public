package com.competitionpartner;

import com.competitionpartner.modules.resume.mapper.ExperienceMapper;
import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Shared real-HTTP account helpers. Contains no inherited test cases. */
abstract class ExperienceApiSupport {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource datasource;
    @MockitoSpyBean ExperienceMapper mapper;
    final ObjectMapper json=new ObjectMapper();
    final List<Long> users=new ArrayList<>();
    final String password="Synthetic-experience-test-password-42";
    @BeforeEach void isolated()throws Exception{assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));try(var c=datasource.getConnection()){assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}}
    @AfterEach void cleanup(){reset(mapper);for(long u:users){
        cleanupPublicationData(u);
        db.update("DELETE FROM experiences WHERE owner_id=?",u);db.update("DELETE FROM user_roles WHERE user_id=?",u);db.update("DELETE FROM user_profiles WHERE user_id=?",u);db.update("DELETE FROM users WHERE id=?",u);}users.clear();}
    void cleanupPublicationData(long u) {
        db.update("DELETE c FROM public_resume_entry_commands c JOIN public_resume_entries e ON e.experience_id=c.experience_id WHERE e.owner_id=?",u);
        db.update("DELETE FROM public_resume_entries WHERE owner_id=?",u);
        db.update("DELETE FROM public_resume_profile_commands WHERE owner_id=?",u);
        db.update("DELETE FROM public_resume_profiles WHERE owner_id=?",u);
        for(String table:List.of("experience_award_verification_command_items","experience_award_verification_commands","experience_award_verification_items")) db.update("DELETE c FROM "+table+" c JOIN experiences e ON e.id=c.experience_id WHERE e.owner_id=?",u);
        db.update("DELETE FROM experience_award_verification_settings WHERE owner_id=?",u);
        db.update("DELETE c FROM experience_verification_commands c JOIN experiences e ON e.id=c.experience_id WHERE e.owner_id=?",u);
        db.update("DELETE FROM experience_verification_settings WHERE owner_id=?",u);
        db.update("DELETE c FROM experience_source_commands c JOIN experiences e ON e.id=c.experience_id WHERE e.owner_id=?",u);
        db.update("DELETE FROM experience_source_settings WHERE owner_id=?",u);
        db.update("DELETE c FROM experience_publication_commands c JOIN experiences e ON e.id=c.experience_id WHERE e.owner_id=?",u);db.update("DELETE FROM experience_publication_settings WHERE owner_id=?",u);
    }
    final class Client {
        final HttpClient http=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        String csrf,email;long user;
        HttpResponse<String> send(String method,String path,Object body,String key,boolean token)throws Exception{
            var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(java.time.Duration.ofSeconds(20));
            if(token && csrf!=null)b.header("X-CSRF-TOKEN",csrf);if(key!=null)b.header("Idempotency-Key",key);if(body!=null)b.header("Content-Type","application/json");
            return http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        void token()throws Exception{csrf=data(send("GET","/auth/csrf",null,null,false),200).get("token").asText();}
        HttpResponse<String> create(Object body,String key)throws Exception{return send("POST","/me/experiences",body,key,true);}
        JsonNode list()throws Exception{return data(send("GET","/me/experiences",null,null,false),200);}
    }
    Client account()throws Exception{
        var c=new Client();c.token();c.email="experience-"+UUID.randomUUID()+"@example.test";
        c.user=data(c.send("POST","/auth/register",Map.of("email",c.email,"password",password,"nickname","合成私有经历用户","ageBand","ADULT"),null,true),201).get("id").asLong();users.add(c.user);
        data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();return c;
    }
    Map<String,Object> content(){var b=new LinkedHashMap<String,Object>();b.put("title","合成自述（非真实参赛）");b.put("categoryCode","TECHNOLOGY");b.put("roleText","");b.put("resultText","");b.put("startDate",null);b.put("endDate",null);return b;}
    JsonNode data(HttpResponse<String> r,int status){assertEquals(status,r.statusCode(),r.body());return json.readTree(r.body()).get("data");}
    String key(){return UUID.randomUUID().toString();}
    Map<String,Object> updateBody(long version,String title){var c=content();c.put("title",title);return new LinkedHashMap<>(Map.of("expectedVersion",version,"content",c));}
    HttpResponse<String> patch(Client c,String id,long version,String title,String key)throws Exception{return c.send("PATCH","/me/experiences/"+id,updateBody(version,title),key,true);}
    String createId(Client c)throws Exception{return data(c.create(content(),key()),201).get("id").asText();}
    JsonNode history(Client c,String id)throws Exception{return data(c.send("GET","/me/experiences/"+id+"/revisions",null,null,false),200);}
}
