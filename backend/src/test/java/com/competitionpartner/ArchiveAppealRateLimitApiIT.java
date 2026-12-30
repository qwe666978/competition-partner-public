package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="app.archive-appeals.submissions-per-minute=2")
class ArchiveAppealRateLimitApiIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Test void submissionLimitCombinesScopesAndIgnoresForgedForwardedAddresses() throws Exception {
        assertEquals("competition_partner_test",jdbc.queryForObject("SELECT DATABASE()",String.class));
        var client=HttpClient.newHttpClient();
        for(int i=1;i<=4;i++) {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/competition-drafts/"+i+"/archive-appeals"))
                .header("X-Forwarded-For","203.0.113."+i).POST(HttpRequest.BodyPublishers.noBody()).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            if(i<=2) assertNotEquals(429,response.statusCode());
            else {assertEquals(429,response.statusCode());assertEquals("60",response.headers().firstValue("Retry-After").orElse(""));}
        }
        var decision=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/admin/archive-appeals/1/decision")).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(429,decision.statusCode());
    }
}
