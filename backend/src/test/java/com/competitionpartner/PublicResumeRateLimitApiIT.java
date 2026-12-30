package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.public-resumes.reads-per-minute=2","app.experiences.reads-per-minute=2",
    "app.experiences.writes-per-minute=2","app.test.public-resume-rate=true"})
class PublicResumeRateLimitApiIT {
    @LocalServerPort int port;
    @Test void guestGetHeadAndAllOwnerPathsUseBoundedBudgetsWithoutTrustingForwardedHeaders() throws Exception {
        var client=HttpClient.newHttpClient();String id="22222222-2222-4222-8222-222222222222";
        String[][] groups={{"GET","/resumes/"+id,"HEAD","/resumes/"+id,"GET","/resumes/"+id},
            {"GET","/me/resume-publication","GET","/me/experiences/"+id+"/publication","HEAD","/me/resume-publication"},
            {"POST","/me/resume-publication","POST","/me/experiences/"+id+"/publication","POST","/me/experiences/"+id+"/publication/withdraw"}};
        for(int g=0;g<groups.length;g++) for(int i=0;i<3;i++) {
            var r=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+groups[g][i*2+1]))
                .header("X-Forwarded-For","203.0.113."+i).method(groups[g][i*2],HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(i==2?429:g==0?404:g==1?401:403,r.statusCode());
            if(i==2) assertEquals("60",r.headers().firstValue("Retry-After").orElse(""));
        }
    }
}
