package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.experiences.reads-per-minute=2","app.experiences.writes-per-minute=2","app.test.rate-limit-context=evidence-decisions"})
class EvidenceDecisionRateLimitApiIT {
    @LocalServerPort int port;
    @Test void decisionSharesWriteBudgetWithClaimAndDoesNotTrustForwardedAddresses() throws Exception {
        var http=HttpClient.newHttpClient();String root="http://127.0.0.1:"+port+"/api/v1/admin/evidence-review-tasks/22222222-2222-4222-8222-222222222222";
        for(int i=0;i<3;i++) {
            var response=http.send(HttpRequest.newBuilder(URI.create(root+(i==1?"/claim":"/decision")))
                .header("X-Forwarded-For","203.0.113."+(10+i)).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(i<2?403:429,response.statusCode());if(i==2)assertEquals("60",response.headers().firstValue("Retry-After").orElseThrow());
        }
    }
}
