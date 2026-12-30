package com.competitionpartner;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

/** Recovery of the feature requires explicit configuration, never schema rollback. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.esports.enabled=true","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000"})
class EsportsEnabledApiIT extends ExperienceLinkTestSupport {
    @Test void explicitEnableRestoresCatalogAndHistoricalDiscovery() throws Exception {
        var c=account();var s=source(c,"ESPORTS",false);
        assertTrue(data(c.send("GET","/features",null,null,false),200).get("esportsEnabled").asBoolean());
        assertTrue(data(c.send("GET","/competition-categories",null,null,false),200).toString().contains("ESPORTS"));
        var page=data(c.send("GET","/competitions?categoryCode=ESPORTS",null,null,false),200);
        assertEquals(1,page.get("total").asInt());
        assertEquals(Long.toString(s.scope()),page.get("items").get(0).get("id").asText());
        assertEquals(200,c.send("GET","/me/game-preference",null,null,false).statusCode());
    }
}
