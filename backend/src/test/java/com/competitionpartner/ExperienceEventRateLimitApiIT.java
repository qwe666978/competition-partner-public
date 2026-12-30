package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.experiences.reads-per-minute=2","app.experiences.writes-per-minute=2","app.test.rate-limit-context=experience-events"})
class ExperienceEventRateLimitApiIT {
    @LocalServerPort int port;
    @Test void separateReadAndWriteQuotasUseRealIpAndDoNotGrantAuthentication()throws Exception{
        var client=HttpClient.newHttpClient();
        for(boolean read:new boolean[]{true,false})for(int i=0;i<3;i++){
            String method=read?"GET":"POST";
            String suffix=i==0?"/synthetic/event-link-candidates":i==1?"/synthetic/event-link":"/synthetic/revisions/1/event-link";
            if(!read)suffix="/synthetic/event-link";
            var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/experiences"+suffix)).header("X-Forwarded-For","203.0.113."+(10+i));
            var r=client.send(builder.method(method,method.equals("GET")?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
            if(i<2)assertEquals(method.equals("GET")?401:403,r.statusCode());else{assertEquals(429,r.statusCode());assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());}
        }
        var me=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me")).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(401,me.statusCode());
    }
}
