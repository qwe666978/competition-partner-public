package com.competitionpartner;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.personal-game.reads-per-minute=2","app.personal-game.writes-per-minute=2"})
class PersonalGameRateLimitApiIT {
    @LocalServerPort int port;
    @Test void realIpQuotasBoundBothRoutesAndIgnoreForwardedHeaders()throws Exception{
        var c=HttpClient.newHttpClient();for(int i=0;i<3;i++){
            var r=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/game-preference")).header("X-Forwarded-For","203.0.113."+i).method(i==1?"HEAD":"GET",HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());assertEquals(i<2?401:429,r.statusCode());if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());
        }
        for(int i=0;i<3;i++){var r=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/game-preference")).PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(i<2?403:429,r.statusCode());}
        var r=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/game-preference")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,r.statusCode());
        assertEquals(401,c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/sport-preference")).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200,c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/matching-games")).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
    }
}
