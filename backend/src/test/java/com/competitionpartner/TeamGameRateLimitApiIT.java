package com.competitionpartner;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.team-schedule-draft.reads-per-minute=2","app.teams.actions-per-minute=2"})
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class TeamGameRateLimitApiIT {
    @LocalServerPort int port;
    @Test void realIpQuotasBoundBothRoutesAndIgnoreForwardedHeaders()throws Exception{
        var c=HttpClient.newHttpClient();for(int i=0;i<3;i++){
            var r=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/1/game-draft")).header("X-Forwarded-For","203.0.113."+i).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(i<2?401:429,r.statusCode());if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());
        }
        for(int i=0;i<3;i++){var r=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/1/game-draft")).PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(i<2?403:429,r.statusCode());}
        var r=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/1/game-draft")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,r.statusCode());
        var sport=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/1/sport-draft")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(401,sport.statusCode());
        var shared=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/1/sport-draft")).PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,shared.statusCode());
    }
}
