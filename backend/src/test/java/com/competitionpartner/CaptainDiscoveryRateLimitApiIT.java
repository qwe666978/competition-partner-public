package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.matching-preview.reads-per-minute=2","app.recommendations.reads-per-minute=2","app.recommendation-sharing.writes-per-minute=2"})
class CaptainDiscoveryRateLimitApiIT {
    @LocalServerPort int port;
    @Test void recommendationAndSharingLimitsUseRealIp()throws Exception {
        var http=HttpClient.newHttpClient();
        for(String path:new String[]{"recommendations/positions","recommendation-sharing"})for(int i=0;i<3;i++){
            var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/"+path)).header("X-Forwarded-For","203.0.113."+(i+10));
            var request=path.equals("recommendation-sharing")?builder.PUT(HttpRequest.BodyPublishers.ofString("{}")).build():builder.GET().build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofString());
            if(i<2)assertTrue(response.statusCode()==401 || response.statusCode()==403,response.body());else assertEquals(429,response.statusCode(),response.body());
        }
    }
    @Test void realIpLimitCannotBeBypassedByForwardedHeaders()throws Exception {
        var http=HttpClient.newHttpClient();
        for(int i=0;i<3;i++) {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/1/candidate-discovery?positionCode=DEV&expectedRecruitmentVersion=2"))
                .header("X-Forwarded-For","203.0.113."+(i+1)).GET().build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofString());
            assertEquals(i<2?401:429,response.statusCode(),response.body());
            if(i==2)assertEquals("60",response.headers().firstValue("retry-after").orElseThrow());
        }
    }
}
