package com.competitionpartner;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP, cookies, CSRF and isolated MySQL. Synthetic history never touches the daily database. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.esports.enabled=false","app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000"})
class EsportsDisabledApiIT extends ExperienceLinkTestSupport {
    @Test void publicSwitchAndCategoriesAreConsistent() throws Exception {
        var c=account();
        assertFalse(data(c.send("GET","/features",null,null,false),200).get("esportsEnabled").asBoolean());
        var categories=data(c.send("GET","/competition-categories",null,null,false),200);
        assertFalse(categories.toString().contains("ESPORTS"));
        assertTrue(categories.toString().contains("SPORTS"));
        assertEquals(403,c.send("GET","/competitions?categoryCode=ESPORTS",null,null,false).statusCode());
        assertEquals(403,c.send("GET","/me/matches/positions?categoryCode=ESPORTS",null,null,false).statusCode());
        assertEquals(403,c.send("GET","/me/recommendations/positions?categoryCode=ESPORTS",null,null,false).statusCode());
        assertEquals(200,c.send("GET","/competitions?categoryCode=SPORTS",null,null,false).statusCode());
    }
    @Test void dedicatedEndpointsCannotBypassSwitch() throws Exception {
        var c=account();
        for(String path:List.of("/matching-games","/me/game-preference","/me/game-platform-preferences","/me/game-region-preferences","/me/game-region-matching-consent")) {
            var response=c.send("GET",path,null,null,false);
            assertEquals(403,response.statusCode(),path+response.body());
            assertEquals("ESPORTS_DISABLED",json.readTree(response.body()).get("code").asText());
        }
        assertEquals(403,c.send("PUT","/me/game-preference",Map.of(),null,true).statusCode());
    }
    @Test void historyRetainedButNewTeamsAndPreviewBlocked() throws Exception {
        var c=account();var s=source(c,"ESPORTS",false);
        assertEquals(200,c.send("GET","/me/teams/"+s.team(),null,null,false).statusCode());
        assertEquals(200,c.send("GET","/competitions/"+s.scope(),null,null,false).statusCode());
        var page=data(c.send("GET","/competitions",null,null,false),200);
        assertFalse(page.get("items").toString().contains("ESPORTS"));
        assertEquals(0,page.get("total").asInt());
        assertEquals(403,c.send("POST","/competitions/"+s.scope()+"/teams",Map.of(),key(),true).statusCode());
        assertEquals(403,c.send("POST","/teams/"+s.team()+"/applications",Map.of(),key(),true).statusCode());
        assertEquals(403,c.send("GET","/me/matches/teams/"+s.team()+"/positions/DEV?expectedRecruitmentVersion=1",null,null,false).statusCode());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM teams WHERE id=?",Integer.class,s.team()));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM competition_revisions WHERE id=?",Integer.class,s.revision()));
    }
    @Test void newEsportsDraftBlockedBeforeStorage() throws Exception {
        var c=account();
        var content=new LinkedHashMap<String,Object>();
        content.put("title","合成停用验证");content.put("categoryCode","ESPORTS");
        content.put("entryMode","TEAM");content.put("locationMode","ONLINE");content.put("timeZone","Asia/Shanghai");
        var identity=Map.of("seriesName","合成停用验证","organizer","合成主办方","editionCode","TEST","editionName","合成届次","scopeCode","MAIN");
        var r=c.send("POST","/me/competition-drafts",Map.of("identity",identity,"content",content),null,true);
        assertEquals(403,r.statusCode(),r.body());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM competition_series WHERE owner_user_id=?",Integer.class,c.user));
    }
    @Test void oldDraftAndAdministratorApprovalCannotReopenEsports() throws Exception {
        var c=account();var s=source(c,"ESPORTS",false);
        db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",c.user);
        data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
        assertEquals(403,c.send("POST","/me/competition-drafts/"+s.scope()+"/submit",Map.of(),key(),true).statusCode());
        assertEquals(403,c.send("POST","/admin/competition-submissions/"+s.revision()+"/approve",Map.of(),key(),true).statusCode());
        assertEquals(403,c.send("GET","/me/teams/"+s.team()+"/recruitment-draft",null,null,false).statusCode());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM competition_revisions WHERE id=?",Integer.class,s.revision()));
        // Unknown invitation IDs must remain controlled input/resource errors, never missing-table 500s.
        var response=c.send("POST","/me/team-invitations/9223372036854775807/accept",Map.of(),key(),true);
        assertTrue(response.statusCode()>=400 && response.statusCode()<500,response.body());
    }
}
