package com.competitionpartner;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.teams.actions-per-minute=2","app.auth-rate-limit.security-actions-per-minute=2","app.team-discovery.requests-per-minute=2"})
class TeamRateLimitApiIT {
    @LocalServerPort int port;
    @Test void nationwideDiscoveryQuotaUsesRealIpAcrossQueriesWithoutBlockingPrivateAuthorization()throws Exception {
        var client=HttpClient.newHttpClient();
        for(int i=0;i<3;i++) {
            String path=i==1?"/recruitment-skills":"/teams?q=synthetic"+i+"&size=1";
            var response=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path))
                .header("X-Forwarded-For","203.0.113."+(50+i)).GET().build(),HttpResponse.BodyHandlers.ofString());
            if(i<2)assertEquals(200,response.statusCode());
            else{assertEquals(429,response.statusCode());assertEquals("60",response.headers().firstValue("Retry-After").orElseThrow());assertTrue(response.body().contains("RATE_LIMITED"));}
        }
        var privateResponse=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(401,privateResponse.statusCode());
        var catalog=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/recruitment-skills")).header("X-Forwarded-For","203.0.113.99").GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(429,catalog.statusCode());assertEquals("60",catalog.headers().firstValue("Retry-After").orElseThrow());
        var activity=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/teams/active-competitions"))
            .GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(429,activity.statusCode());
    }
    @Test void differentTargetsAndForwardedHeadersShareRealIpQuota() throws Exception {
        var client=HttpClient.newHttpClient();
        for(int i=0;i<3;i++){
            String path=i==2?"/me/teams/3/dissolve":"/competitions/"+(i+1)+"/teams";
            var r=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).header("X-Forwarded-For","203.0.113."+i).POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
            if(i<2)assertNotEquals(429,r.statusCode());else{assertEquals(429,r.statusCode());assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());}
        }
        var saved=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/4/recruitment-draft")).PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(429,saved.statusCode());
        var submission=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/4/recruitment-submissions")).POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,submission.statusCode());
        var claim=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/admin/team-recruitment-submissions/5/claim")).header("X-Forwarded-For","203.0.113.99").POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,claim.statusCode());
        var reject=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/admin/team-recruitment-submissions/5/reject")).header("X-Forwarded-For","203.0.113.98").POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,reject.statusCode());
        var readiness=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/admin/team-recruitment-submissions/5/readiness")).header("X-Forwarded-For","203.0.113.97").GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,readiness.statusCode());
        var preview=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/5/source-migration-preview")).header("X-Forwarded-For","203.0.113.95").GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,preview.statusCode());assertEquals("60",preview.headers().firstValue("Retry-After").orElseThrow());
        var migration=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/teams/5/source-migrations")).header("X-Forwarded-For","203.0.113.94").POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,migration.statusCode());
        var approval=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/admin/team-recruitment-submissions/5/approve")).POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(429,approval.statusCode());
        for(var path:new String[]{"/teams/7/applications","/me/team-applications/8/withdraw","/me/teams/7/applications/8/reject","/me/teams/7/applications/8/approve","/me/team-memberships/8/leave","/me/teams/7/memberships/8/remove","/me/teams/7/captain-transfers","/me/captain-transfers/8/withdraw","/me/captain-transfers/8/reject","/me/captain-transfers/8/accept","/me/teams/7/invitations","/me/team-invitations/8/withdraw","/me/team-invitations/8/reject","/me/team-invitations/8/accept","/me/teams/7/close-recruitment","/me/teams/7/complete","/me/teams/7/recruitment-draft/revise"}){
            var application=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).header("X-Forwarded-For","203.0.113.96").POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(429,application.statusCode());assertEquals("60",application.headers().firstValue("Retry-After").orElseThrow());
        }
        for(int i=0;i<3;i++) {
            String path=i==2?"/me/blocks/9":"/me/invitation-settings";
            var response=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).header("X-Forwarded-For","203.0.113."+(150+i)).PUT(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
            if(i<2)assertNotEquals(429,response.statusCode());else{assertEquals(429,response.statusCode());assertEquals("60",response.headers().firstValue("Retry-After").orElseThrow());}
        }
    }
}
