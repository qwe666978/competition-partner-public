package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=2","app.auth-rate-limit.logins-per-minute=2"})
class AuthRateLimitApiIT {
    @LocalServerPort int port;
    @Test void encodedEquivalentLoginPathsCannotBypassLimit() throws Exception {
        var client=HttpClient.newHttpClient();
        for (int i=0;i<3;i++) {
            String path=i==1?"/api/v1/auth/%6cogin":"/api/v1/auth/login";
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString("{}" )).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            assertEquals(i<2?403:429,response.statusCode(),response.body());
        }
    }
}
