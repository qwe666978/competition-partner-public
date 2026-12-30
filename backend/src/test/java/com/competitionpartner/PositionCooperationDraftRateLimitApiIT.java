package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.teams.actions-per-minute=2","app.position-cooperation-draft.reads-per-minute=2"})
class PositionCooperationDraftRateLimitApiIT {
    @LocalServerPort int port;
    @Test void readQuotaAndSharedWriteQuotaUseRealIpRatherThanForwardedHeaders()throws Exception {
        var http=HttpClient.newHttpClient();
        for(String method:new String[]{"GET","PUT"})for(int i=0;i<3;i++) {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/1/position-cooperation-draft")).header("X-Forwarded-For","203.0.113."+(10+i));
            var response=http.send(request.method(method,method.equals("GET")?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
            if(i<2)assertEquals(method.equals("GET")?401:403,response.statusCode());else{assertEquals(429,response.statusCode());assertEquals("60",response.headers().firstValue("Retry-After").orElseThrow());}
        }
        for(String path:new String[]{"/competitions/1/teams","/me/teams/1/matching-draft"}) {
            var response=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).method(path.endsWith("matching-draft")?"PUT":"POST",HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,response.statusCode());
        }
        var unaffected=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(401,unaffected.statusCode());
    }
}
