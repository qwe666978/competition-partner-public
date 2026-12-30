package com.competitionpartner;
import java.net.*;import java.net.http.*;
import org.junit.jupiter.api.Test;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.boot.test.web.server.LocalServerPort;import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.experiences.reads-per-minute=2","app.experiences.writes-per-minute=2","app.test.rate-limit-context=publication-settings"})
class PublicationSettingsRateLimitApiIT {
 @LocalServerPort int port;
 @Test void settingsAndPreviewShareExistingReadWriteBudgets()throws Exception{var c=HttpClient.newHttpClient();String root="http://127.0.0.1:"+port+"/api/v1/me/experiences/22222222-2222-4222-8222-222222222222/publication-settings";for(String method:new String[]{"POST","GET"})for(int i=0;i<3;i++){var r=c.send(HttpRequest.newBuilder(URI.create(root+(method.equals("GET")&&i>0?"/preview":""))).header("X-Forwarded-For","203.0.113."+i).method(method.equals("GET")&&i==2?"HEAD":method,HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());assertEquals(i<2?(method.equals("POST")?403:401):429,r.statusCode());}}
}
