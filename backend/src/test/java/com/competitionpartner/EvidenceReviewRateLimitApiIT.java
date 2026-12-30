package com.competitionpartner;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.experiences.reads-per-minute=2","app.experiences.writes-per-minute=2","app.test.rate-limit-context=evidence-review-submission"})
class EvidenceReviewRateLimitApiIT {
    @LocalServerPort int port;
    @Test void submissionWithdrawalAndReadsShareExperienceQuotasWithoutTrustingForwardedHeaders()throws Exception{
        var c=HttpClient.newHttpClient();String root="http://127.0.0.1:"+port+"/api/v1/me/experiences/synthetic/revisions/1/evidence-reviews";
        for(String method:new String[]{"POST","GET"})for(int i=0;i<3;i++){
            String path=i>0?root+"/22222222-2222-4222-8222-222222222222"+(method.equals("POST")?"/withdraw":""):root;
            var r=c.send(HttpRequest.newBuilder(URI.create(path)).header("X-Forwarded-For","203.0.113."+(i+10)).method(method,HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(i<2?(method.equals("POST")?403:401):429,r.statusCode());
            if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());
        }
    }
}
