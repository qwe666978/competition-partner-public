package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.game-regions.reads-per-minute=2","app.game-regions.writes-per-minute=2",
    "app.game-platforms.reads-per-minute=2","app.game-platforms.writes-per-minute=2"
})
class GameRegionRateLimitApiIT {
    @LocalServerPort int port;
    @Test void regionQuotasSpanGamesPlatformsAndActionsWithoutConsumingParentQuota()throws Exception{
        var client=HttpClient.newHttpClient();
        for(int i=0;i<3;i++){
            String path=(i==2?"/admin":"")+"/matching-games/"+(900000+i)+"/platforms/"+(910000+i)+"/regions";
            var r=send(client,"GET",path,i);
            assertEquals(i==2?429:404,r.statusCode());
            if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());
        }
        assertEquals(404,send(client,"GET","/matching-games/900010/platforms",10).statusCode());
        String root="/admin/matching-games/900001/platforms/910001/regions";
        for(int i=0;i<3;i++){
            var r=send(client,i==0?"POST":"PUT",root+(i==0?"":"/920001/"+(i==1?"name":"state")),i);
            assertEquals(i==2?429:403,r.statusCode());
            if(i==2)assertEquals("60",r.headers().firstValue("Retry-After").orElseThrow());
        }
        assertEquals(403,send(client,"POST","/admin/matching-games/900001/platforms",10).statusCode());
    }
    private HttpResponse<String> send(HttpClient client,String method,String path,int forwarded)throws Exception{
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path))
                .header("X-Forwarded-For","198.51.100."+forwarded).method(method,HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
    }
}
