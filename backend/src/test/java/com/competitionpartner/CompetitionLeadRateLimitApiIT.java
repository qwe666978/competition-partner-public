package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="app.competition-leads.submissions-per-minute=2")
class CompetitionLeadRateLimitApiIT {
    @LocalServerPort int port;
    @Test void actualPeerIpBucketCannotBeBypassedWithForwardedHeaders() throws Exception {
        var client=HttpClient.newHttpClient();
        for(int i=0;i<3;i++) {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/competition-leads"))
                .header("X-Forwarded-For","192.0.2."+(i+1)).POST(HttpRequest.BodyPublishers.noBody()).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            assertEquals(i<2?403:429,response.statusCode());
            if(i==2) assertEquals("60",response.headers().firstValue("Retry-After").orElseThrow());
        }
    }
}
