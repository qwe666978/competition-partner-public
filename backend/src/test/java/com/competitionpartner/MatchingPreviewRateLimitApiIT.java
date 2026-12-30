package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.matching-preview.reads-per-minute=2"})
class MatchingPreviewRateLimitApiIT {
    @LocalServerPort int port;
    @Test void realIpQuotaDoesNotTrustForwardedHeaders()throws Exception{
        var http=HttpClient.newHttpClient();
        for(int i=0;i<3;i++){
            var response=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/matches/teams/1/positions/DEV?expectedRecruitmentVersion=1")).header("X-Forwarded-For","203.0.113."+i).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(i<2?401:429,response.statusCode());if(i==2)assertEquals("60",response.headers().firstValue("Retry-After").orElseThrow());
        }
        assertEquals(401,http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me")).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
    }
}
