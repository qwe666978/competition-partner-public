package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.discovery-settings.reads-per-minute=2","app.discovery-settings.writes-per-minute=2"})
class DiscoverySettingsRateLimitApiIT {
    @LocalServerPort int port;
    @Test void independentReadWriteAndOtherSettingsQuotasIgnoreForwardedIp()throws Exception {
        var client=HttpClient.newHttpClient();
        for(String method:new String[]{"GET","PUT"})for(int i=0;i<3;i++){
            var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/me/discovery-settings")).header("X-Forwarded-For","203.0.113."+(10+i));
            var result=client.send(builder.method(method,method.equals("GET")?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
            if(i<2)assertEquals(method.equals("GET")?401:403,result.statusCode());
            else{assertEquals(429,result.statusCode());assertEquals("60",result.headers().firstValue("Retry-After").orElseThrow());}
        }
        for(String path:new String[]{"me","me/matching-consent","me/invitation-settings"}){
            var result=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1/"+path)).GET().build(),HttpResponse.BodyHandlers.ofString());assertEquals(401,result.statusCode());
        }
    }
}
