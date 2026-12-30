package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP and isolated MySQL: public vocabulary is not a personal skill profile. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="app.team-discovery.requests-per-minute=1000")
class PublicSkillCatalogApiIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    final ObjectMapper json=new ObjectMapper();
    @BeforeEach void isolated(){assertEquals("competition_partner_test",db.queryForObject("SELECT DATABASE()",String.class));}
    HttpResponse<String> get(String path)throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).GET().build(),HttpResponse.BodyHandlers.ofString());
    }
    JsonNode skills()throws Exception {var response=get("/recruitment-skills");assertEquals(200,response.statusCode());return json.readTree(response.body()).get("data");}
    @Test void guestGetsOnlyEnabledDictionaryFieldsInStableOrder()throws Exception {
        var result=skills();assertTrue(result.isArray());assertFalse(result.isEmpty());
        var expected=db.queryForList("SELECT CAST(id AS CHAR) FROM skills WHERE enabled=TRUE ORDER BY domain,id",String.class);
        var ids=new ArrayList<String>();
        for(var skill:result){
            var keys=new HashSet<String>();skill.properties().forEach(e->keys.add(e.getKey()));
            assertEquals(Set.of("id","domain","code","name"),keys);
            assertTrue(skill.get("id").isString());assertTrue(skill.get("id").asText().matches("[1-9][0-9]*"));
            assertFalse(skill.get("name").asText().isBlank());ids.add(skill.get("id").asText());
        }
        assertEquals(expected,ids);assertEquals(ids.size(),new HashSet<>(ids).size());
        assertEquals(result,skills());
    }
    @Test void disabledSkillDisappearsAndReenableIsVisibleWithoutCachedResult()throws Exception {
        String id=skills().get(0).get("id").asText();
        try{db.update("UPDATE skills SET enabled=FALSE WHERE id=?",Long.parseLong(id));for(var skill:skills())assertNotEquals(id,skill.get("id").asText());}
        finally{db.update("UPDATE skills SET enabled=TRUE WHERE id=?",Long.parseLong(id));}
        assertTrue(skills().valueStream().anyMatch(skill->id.equals(skill.get("id").asText())));
    }
    @Test void strictQueriesDoNotOpenPrivateProfileOrWriteRoutes()throws Exception {
        for(String query:List.of("?role=ADMIN","?userId=1","?enabled=false","?page=1","?q=","?skillId=1&skillId=2"))assertEquals(400,get("/recruitment-skills"+query).statusCode(),query);
        assertEquals(401,get("/profile-options").statusCode());assertEquals(401,get("/me/matching-profile").statusCode());
        var post=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/recruitment-skills")).POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(403,post.statusCode());
    }
    @Test void publicReadsAreNoStoreAndDoNotCreateUsersOrBusinessReceipts()throws Exception {
        long users=db.queryForObject("SELECT COUNT(*) FROM users",Long.class),receipts=db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class);
        for(int i=0;i<2;i++){var response=get("/recruitment-skills");assertEquals(200,response.statusCode());assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));}
        assertEquals(users,db.queryForObject("SELECT COUNT(*) FROM users",Long.class));assertEquals(receipts,db.queryForObject("SELECT COUNT(*) FROM business_idempotency",Long.class));
    }
}
