package com.competitionpartner;
import java.net.*;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.experiences.reads-per-minute=2","app.experiences.writes-per-minute=2","app.test.award-verification-rate=true"})
class AwardVerificationRateLimitApiIT {
    @LocalServerPort int port;
    @Test void newSourceGetHeadAndPostShareExistingBudgets() throws Exception {
        var client=HttpClient.newHttpClient();String base="http://127.0.0.1:"+port+"/api/v1/me/experiences/22222222-2222-4222-8222-222222222222/";
        for(String method:new String[]{"GET","POST"}) for(int i=0;i<3;i++) {
            var response=client.send(HttpRequest.newBuilder(URI.create(base+(i==0?"publication-settings":"award-verification-settings"))).header("X-Forwarded-For","203.0.113."+i)
                .method(method.equals("GET")&&i==2?"HEAD":method,HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(i==2?429:method.equals("GET")?401:403,response.statusCode());
        }
    }
}
