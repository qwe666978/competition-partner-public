package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.personal-game-platforms.reads-per-minute=2","app.personal-game-platforms.writes-per-minute=2"})
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class PersonalGamePlatformRateLimitApiIT {
    @LocalServerPort int port;
    @Test void readAndWriteQuotasSpanProjectsAndIgnoreForwardedIps()throws Exception {
        var c=HttpClient.newHttpClient();
        for(String method:new String[]{"GET","PUT"})for(int i=0;i<3;i++) {
            String actual=method.equals("GET") && i==1?"HEAD":method;
            String route="/api/v1/me/game-platform-preferences"+(method.equals("GET") && i==0?"":"/"+(90000+i));
            var r=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+route))
                    .header("X-Forwarded-For","203.0.113."+i).method(actual,method.equals("PUT")?HttpRequest.BodyPublishers.ofString("{}"):HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(i==2?429:method.equals("GET")?401:403,r.statusCode());
            if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());
        }
    }
}
