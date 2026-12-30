package com.competitionpartner;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.experiences.reads-per-minute=2","app.experiences.writes-per-minute=2","app.test.rate-limit-context=experience-awards"})
class ExperienceAwardRateLimitApiIT {
    @LocalServerPort int port;
    @Test void awardsShareExistingExperienceQuotasAndForwardedAddressesCannotBypassThem()throws Exception{
        var client=HttpClient.newHttpClient();
        for(boolean read:new boolean[]{true,false})for(int i=0;i<3;i++){
            String suffix=read?(i==0?"/synthetic/awards":i==1?"/synthetic/revisions/1/awards":"/synthetic"):"/synthetic/awards";
            var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/experiences"+suffix)).header("X-Forwarded-For","203.0.113."+(i+10));
            var r=client.send(b.method(read?"GET":"POST",read?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(i<2?(read?401:403):429,r.statusCode());if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());
        }
    }
}
