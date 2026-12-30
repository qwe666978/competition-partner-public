package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.sport-positions.reads-per-minute=2", "app.sport-positions.writes-per-minute=2"
})
class SportPositionRateLimitApiIT {
    @LocalServerPort int port;
    @Test void quotasSpanParentsAdminRoutesAndWriteKindsAndIgnoreForwardedIp() throws Exception {
        var client = HttpClient.newHttpClient();
        for (int i = 0; i < 3; i++) {
            String path = i < 2 ? "/matching-sports/" + (900000 + i) + "/positions"
                    : "/admin/matching-sports/900002/positions";
            var response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
                    .header("X-Forwarded-For", "203.0.113." + i).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(i < 2 ? 404 : 429, response.statusCode());
            if (i == 2) assertEquals("60", response.headers().firstValue("Retry-After").orElseThrow());
        }
        for (int i = 0; i < 3; i++) {
            String path = "/admin/matching-sports/" + (900000 + i) + "/positions" + (i == 2 ? "/1/name" : "");
            var response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
                    .header("X-Forwarded-For", "198.51.100." + i)
                    .method(i == 2 ? "PUT" : "POST", HttpRequest.BodyPublishers.ofString("{}"))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(i < 2 ? 403 : 429, response.statusCode());
            if (i == 2) assertEquals("60", response.headers().firstValue("Retry-After").orElseThrow());
        }
    }
}
