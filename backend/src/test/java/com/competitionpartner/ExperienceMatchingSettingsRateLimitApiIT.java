package com.competitionpartner;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import com.competitionpartner.modules.auth.config.AuthRateLimitFilter;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real default 60/5 quotas and HTTP; a fixed test clock prevents a minute rollover. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExperienceMatchingSettingsRateLimitApiIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @MockitoBean Clock clock;
    @Autowired AuthRateLimitFilter limiter;
    @Value("${app.experience-matching-settings.reads-per-minute:60}") int reads;
    @Value("${app.experience-matching-settings.writes-per-minute:5}") int writes;

    @Test void defaultQuotasShareGetHeadIgnoreForwardedIpAndKeepReadWriteAndAuthenticationSeparate() throws Exception {
        assertEquals("competition_partner_test", db.queryForObject("SELECT DATABASE()", String.class));
        assertEquals(60, reads);
        assertEquals(5, writes);
        Instant now = Instant.parse("2026-12-02T00:00:00Z");
        when(clock.millis()).thenReturn(now.toEpochMilli());
        when(clock.instant()).thenReturn(now);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        // This filter owns a clock rather than using the application Clock bean.
        // Inject the fixed test clock into the actual limiter, keeping 60/5 intact.
        ReflectionTestUtils.setField(limiter, "clock", clock);
        var client = HttpClient.newHttpClient();
        for (int i = 0; i < reads; i++) {
            String method = i % 2 == 0 ? "GET" : "HEAD";
            assertEquals(401, send(client, method, i).statusCode());
        }
        for (String method : new String[]{"GET", "HEAD"}) {
            var rejected = send(client, method, 100);
            assertEquals(429, rejected.statusCode());
            assertEquals("60", rejected.headers().firstValue("Retry-After").orElseThrow());
        }
        // Exhausting reads does not consume the independent five-write allowance.
        for (int i = 0; i < writes; i++) {
            assertEquals(403, send(client, "PUT", i + 150).statusCode());
        }
        var rejected = send(client, "PUT", 200);
        assertEquals(429, rejected.statusCode());
        assertEquals("60", rejected.headers().firstValue("Retry-After").orElseThrow());
        assertTrue(rejected.body().contains("RATE_LIMITED"));
        var me = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/me"))
            .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, me.statusCode());
    }

    HttpResponse<String> send(HttpClient client, String method, int suffix) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/me/experience-matching-settings"))
            .timeout(Duration.ofSeconds(10))
            .header("X-Forwarded-For", "203.0.113." + suffix);
        if (method.equals("PUT")) request.header("Content-Type", "application/json");
        return client.send(request.method(method, method.equals("PUT")
            ? HttpRequest.BodyPublishers.ofString("{}") : HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString());
    }
}
