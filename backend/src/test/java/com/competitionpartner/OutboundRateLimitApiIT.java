package com.competitionpartner;

import com.competitionpartner.modules.competition.service.OutboundDnsResolver;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.outbound-links.requests-per-minute=2"})
class OutboundRateLimitApiIT {
    @LocalServerPort int port;
    @MockitoBean OutboundDnsResolver dns;
    @Test void equivalentPathsAndForgedForwardedAddressesShareTheActualClientBudget() throws Exception {
        var client=HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        for (int i=0;i<3;i++) {
            String path=i==1?"/api/v1/competition-%6cinks/9223372036854775807":"/api/v1/competition-links/9223372036854775807";
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(10))
                .header("X-Forwarded-For","8.8.8."+(i+1)).GET().build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            assertEquals(i<2?404:429,response.statusCode(),response.body());
            if(i==2) {assertEquals("60",response.headers().firstValue("Retry-After").orElse(""));assertTrue(response.body().contains("RATE_LIMITED"));}
            assertTrue(response.headers().firstValue("Location").isEmpty());
        }
        verifyNoInteractions(dns);
    }
}
