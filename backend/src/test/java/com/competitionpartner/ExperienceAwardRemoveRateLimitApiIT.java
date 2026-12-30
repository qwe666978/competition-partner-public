package com.competitionpartner;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.experiences.reads-per-minute=2","app.experiences.writes-per-minute=2","app.test.rate-limit-context=experience-award-remove"})
class ExperienceAwardRemoveRateLimitApiIT {
    @LocalServerPort int port;
    @Test void removalSharesPostPatchQuotaAndForwardedIpCannotBypass()throws Exception{var c=HttpClient.newHttpClient();for(int i=0;i<3;i++){String root="http://127.0.0.1:"+port+"/api/v1/me/experiences/synthetic/awards";String target=i==0?root:i==1?root+"/22222222-2222-4222-8222-222222222222":root+"/22222222-2222-4222-8222-222222222222/remove";var r=c.send(HttpRequest.newBuilder(URI.create(target)).header("X-Forwarded-For","203.0.113."+(i+10)).method(i==1?"PATCH":"POST",HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(i<2?403:429,r.statusCode());if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());}}
}
