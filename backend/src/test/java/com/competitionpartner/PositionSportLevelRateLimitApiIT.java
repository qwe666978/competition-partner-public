package com.competitionpartner;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.team-schedule-draft.reads-per-minute=2","app.teams.actions-per-minute=2","app.position-sport-level.test-context=quota"})
class PositionSportLevelRateLimitApiIT {
    @LocalServerPort int port;
    @Test void getAndHeadShareQuotaAndWritesShareTeamActions()throws Exception{
        var c=HttpClient.newHttpClient();String path="/api/v1/me/teams/1/positions/DEV/sport-level-draft";
        for(int i=0;i<3;i++){
            var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path+(i==1?"/available-scale":""))).header("X-Forwarded-For","203.0.113."+i);
            var r=c.send(builder.method(i==1?"HEAD":"GET",HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());assertEquals(i<2?401:429,r.statusCode());if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());
        }
        for(int i=0;i<3;i++){String p=i==1?"/api/v1/me/teams/1/sport-draft":path;var r=c.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+p)).PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(i<2?403:429,r.statusCode());}
    }
}
