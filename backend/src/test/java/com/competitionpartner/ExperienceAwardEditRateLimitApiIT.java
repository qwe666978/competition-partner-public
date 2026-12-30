package com.competitionpartner;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.experiences.reads-per-minute=2","app.experiences.writes-per-minute=2","app.test.rate-limit-context=experience-award-edit"})
class ExperienceAwardEditRateLimitApiIT {
    @LocalServerPort int port;
    @Test void patchSharesExperienceWriteQuotaAndForwardedHeadersCannotBypass()throws Exception{var client=HttpClient.newHttpClient();for(int i=0;i<3;i++){var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/experiences/synthetic/awards"+(i==0?"":"/22222222-2222-4222-8222-222222222222"))).header("X-Forwarded-For","203.0.113."+(i+10));var r=client.send(b.method(i==0?"POST":"PATCH",HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());assertEquals(i<2?403:429,r.statusCode());if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());}}
}
