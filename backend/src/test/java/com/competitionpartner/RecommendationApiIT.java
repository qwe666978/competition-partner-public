package com.competitionpartner;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP and isolated MySQL; all source records are explicitly synthetic. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.matching-preview.reads-per-minute=1000","app.recommendations.reads-per-minute=1000","app.recommendation-sharing.writes-per-minute=1000","app.esports.enabled=false"})
class RecommendationApiIT extends CaptainDiscoveryApiIT {
    final List<Long> sports=new ArrayList<>(),cities=new ArrayList<>(),venues=new ArrayList<>();
    void requirements(Fixture f) {
        db.update("INSERT INTO team_submission_position_cooperation_rules VALUES(?,?,'ONLINE_ONLY')",f.submission(),f.position());
        db.update("INSERT INTO team_submission_position_location_rules VALUES(?,?,'ANY_CITY')",f.submission(),f.position());
        db.update("INSERT INTO team_submission_position_experience_rules VALUES(?,?,'UNLIMITED',NULL)",f.submission(),f.position());
        db.update("INSERT INTO team_submission_position_time_rules VALUES(?,?,'NOT_REQUIRED',NULL,FALSE)",f.submission(),f.position());
        for(var tag:List.of(List.of("GOAL","LEARNING"),List.of("COOPERATION","ASYNC")))
            db.update("INSERT INTO team_submission_matching_tags VALUES(?,?,?,?)",f.submission(),f.source().team(),tag.get(0),tag.get(1));
    }
    void traits(Client c) {
        db.update("INSERT INTO user_matching_consents(user_id,version,use_skills,use_common_time,use_goals,use_preferences,display_skills,display_common_time,display_goals,display_preferences,updated_at) VALUES(?,1,FALSE,TRUE,TRUE,TRUE,FALSE,TRUE,TRUE,TRUE,UTC_TIMESTAMP(6))",c.user);
        db.update("INSERT INTO user_cooperation_preferences(user_id,version,mode,use_for_matching,display_summary,updated_at) VALUES(?,1,'ONLINE_ONLY',TRUE,TRUE,UTC_TIMESTAMP(6))",c.user);
        for(var tag:List.of(List.of("GOAL","LEARNING"),List.of("COOPERATION","ASYNC")))
            db.update("INSERT INTO user_preference_tags(user_id,kind,code) VALUES(?,?,?)",c.user,tag.get(0),tag.get(1));
    }
    String recommended(Fixture f){return "/me/teams/"+f.source().team()+"/recommendations/DEV?expectedRecruitmentVersion=2";}
    JsonNode recommendedPage(Fixture f)throws Exception{return data(f.captain().send("GET",recommended(f),null,null,false),200);}
    JsonNode own(Client c,Fixture f)throws Exception{return data(c.send("GET","/me/recommendations/positions?scopeId="+f.source().scope(),null,null,false),200);}
    @AfterEach void cleanupRecommendations(){
        for(long u:users)for(String table:List.of("user_recommendation_sharing","user_matching_consents","user_cooperation_preferences","user_preference_tags","user_sport_matching_consents","user_sport_venue_matching_consents","user_sport_venue_choices","user_sport_venue_preferences","user_sport_choices","user_sport_preferences"))db.update("DELETE FROM "+table+" WHERE user_id=?",u);
        for(long s:snapshots.values())for(String table:List.of("team_submission_matching_tags","team_submission_position_time_rules","team_submission_position_experience_rules","team_submission_position_location_rules","team_submission_position_cooperation_rules","team_submission_position_sport_levels","team_submission_position_sport_rules","team_submission_sport_venue_choices","team_submission_sport_venues","team_submission_sports"))db.update("DELETE FROM "+table+" WHERE submission_id=?",s);
        for(long id:venues)db.update("DELETE FROM matching_sport_venues WHERE id=?",id);
        for(long id:cities)db.update("DELETE FROM matching_cities WHERE id=?",id);
        for(long id:sports)db.update("DELETE FROM matching_sports WHERE id=?",id);
        venues.clear();cities.clear();sports.clear();
    }
    @Test void bothDirectionsScoreAuthorizedRealTraitsAndKeepOfficialEligibilityUnknown()throws Exception{
        var f=fixture();requirements(f);var c=account();traits(c);flags(c,true,true);
        for(var p:List.of(own(c,f),recommendedPage(f))){var item=p.at("/items/0");assertEquals("RANKED",item.get("status").asText());assertEquals(65,item.get("score").asInt());assertEquals(.65,item.get("coverage").asDouble(),.00001);assertTrue(item.get("officialEligibility").asText().contains("待本人及主办方确认"));assertFalse(item.get("reasons").isEmpty());assertFalse(p.toString().contains(c.email));assertFalse(p.toString().contains("submissionId"));}
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,f.source().team()));
    }
    @Test void matchingSetupOnlyReportsTheSessionOwnersFieldStates() throws Exception {
        var c=account(); traits(c);
        var other=account();
        String path="/me/matching-setup?area=general";
        assertEquals(401,new Client().send("GET",path,null,null,false).statusCode());
        for(String invalid:List.of("?area=general&userId="+other.user,"?area=sports&area=sports","?area=all","?area=GENERAL","?area="))
            assertEquals(400,c.send("GET","/me/matching-setup"+invalid,null,null,false).statusCode());
        assertEquals(403,c.send("GET","/me/matching-setup?area=esports",null,null,false).statusCode());
        var response=c.send("GET",path,null,null,false);
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        var summary=data(response,200);
        assertEquals(2,summary.size());
        assertEquals("general",summary.get("area").asText());
        var checks=summary.get("checks");
        assertEquals(7,checks.size());
        for (var check:checks) {
            assertEquals(4,check.size());
            for (String name:List.of("field","state","useForMatching","requiresBaseConsent")) assertTrue(check.has(name));
        }
        assertEquals("GOALS",checks.at("/2/field").asText());
        assertEquals("FILLED",checks.at("/2/state").asText());
        assertTrue(checks.at("/2/useForMatching").asBoolean());
        assertEquals("UNDECLARED",checks.at("/6/state").asText());
        assertFalse(summary.toString().matches(".*(LEARNING|ASYNC|ONLINE_ONLY|userId|version|email).*"));
        var second=data(other.send("GET",path,null,null,false),200).get("checks");
        assertEquals("EMPTY",second.at("/2/state").asText());
        assertFalse(second.at("/2/useForMatching").asBoolean());
        db.update("UPDATE user_matching_consents SET use_goals=FALSE,display_goals=FALSE,version=2 WHERE user_id=?",c.user);
        var revoked=data(c.send("GET",path,null,null,false),200).at("/checks/2");
        assertEquals("FILLED",revoked.get("state").asText());
        assertFalse(revoked.get("useForMatching").asBoolean());
    }
    @Test void emptyReasonsDistinguishPublicPoolWithoutRevealingPrivateFilters() throws Exception {
        var f=fixture();requirements(f);var c=account();traits(c);flags(c,true,true);
        assertTrue(own(c,f).get("emptyReason").isNull());
        var none=data(c.send("GET","/me/recommendations/positions?categoryCode=SPORTS&scopeId="+f.source().scope(),null,null,false),200);
        assertEquals("NO_PUBLIC_POSITIONS",none.get("emptyReason").asText());
        db.update("UPDATE user_cooperation_preferences SET mode='OFFLINE_ONLY' WHERE user_id=?",c.user);
        assertEquals("NO_AVAILABLE_MATCH",own(c,f).get("emptyReason").asText());
        var path=recommended(f)+"&candidateId="+c.user;
        var hidden=data(f.captain().send("GET",path,null,null,false),200);
        assertEquals("NO_VISIBLE_CANDIDATES",hidden.get("emptyReason").asText());
        assertTrue(hidden.get("items").isEmpty());
        assertFalse(hidden.toString().contains("OFFLINE_ONLY"));
        flags(c,false,false);
        var optedOut=data(f.captain().send("GET",path,null,null,false),200);
        assertEquals(hidden.get("emptyReason"),optedOut.get("emptyReason"));
        assertTrue(optedOut.get("items").isEmpty());
    }
    @Test void allFourCreativeDomainsUseTheirOwnCategoryAndRejectActorSpoofing()throws Exception{
        var f=fixture();requirements(f);var c=account();traits(c);flags(c,true,true);
        for(String domain:List.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS")){
            db.update("UPDATE competition_revisions SET category_code=? WHERE id=?",domain,f.source().revision());
            var p=data(c.send("GET","/me/recommendations/positions?scopeId="+f.source().scope()+"&categoryCode="+domain,null,null,false),200);
            assertEquals(domain,p.at("/items/0/categoryCode").asText());assertEquals(65,p.at("/items/0/score").asInt());
        }
        for(String suffix:List.of("&actorId="+c.user,"&role=ADMIN","&sort=SCORE_DESC&sort=DEADLINE_ASC"))
            assertEquals(400,f.captain().send("GET",recommended(f)+suffix,null,null,false).statusCode());
    }
    @Test void displayRevocationRemovesExternalContributionButKeepsSelfCalculation()throws Exception{
        var f=fixture();requirements(f);var c=account();traits(c);flags(c,true,true);
        assertEquals(65,recommendedPage(f).at("/items/0/score").asInt());
        db.update("UPDATE user_matching_consents SET display_preferences=FALSE,version=2 WHERE user_id=?",c.user);
        var item=recommendedPage(f).at("/items/0");assertEquals("INSUFFICIENT_PROFILE",item.get("status").asText());assertTrue(item.get("score").isNull());assertEquals(.35,item.get("coverage").asDouble(),.00001);
        assertEquals(65,own(c,f).at("/items/0/score").asInt());
        db.update("UPDATE user_cooperation_preferences SET display_summary=FALSE,version=2 WHERE user_id=?",c.user);
        var pending=recommendedPage(f).at("/items/0");assertEquals("NEEDS_CONFIRMATION",pending.get("status").asText());assertTrue(pending.get("score").isNull());assertTrue(pending.get("reasons").isEmpty());
    }
    @Test void hardFailureExcludedMissingUnknownAndCandidatePoolDoesNotNormalizeScore()throws Exception{
        var f=fixture();requirements(f);var yes=account();traits(yes);flags(yes,true,true);var no=account();traits(no);flags(no,true,true);
        db.update("UPDATE user_cooperation_preferences SET mode='OFFLINE_ONLY' WHERE user_id=?",no.user);
        var p=recommendedPage(f);assertEquals(1,p.get("items").size());assertEquals(Long.toString(yes.user),p.at("/items/0/userId").asText());assertEquals(65,p.at("/items/0/score").asInt());
        var one=data(f.captain().send("GET",recommended(f)+"&candidateId="+yes.user,null,null,false),200);assertEquals(p.at("/items/0/score"),one.at("/items/0/score"));
        db.update("DELETE FROM user_cooperation_preferences WHERE user_id=?",no.user);assertEquals("NEEDS_CONFIRMATION",recommendedPage(f).at("/items/1/status").asText());
    }
    @Test void cursorRevalidatesFlagsAndDoesNotContinueAChangedRanking()throws Exception{
        var f=fixture();requirements(f);var candidates=new ArrayList<Client>();
        for(int i=0;i<21;i++){var c=account();flags(c,true,true);candidates.add(c);}
        var first=recommendedPage(f);assertEquals(20,first.get("items").size());assertTrue(first.get("hasMore").asBoolean());String cursor=first.get("nextCursor").asText();
        var next=data(f.captain().send("GET",recommended(f)+"&cursor="+cursor,null,null,false),200);assertEquals(1,next.get("items").size());
        flags(candidates.get(0),false,true);assertEquals(409,f.captain().send("GET",recommended(f)+"&cursor="+cursor,null,null,false).statusCode());
        assertEquals(400,f.captain().send("GET",recommended(f)+"&sort=DEADLINE_ASC&cursor="+cursor,null,null,false).statusCode());
    }
    @Test void positionsRequireCaptainAndEsportsCannotBypassDisabledSwitch()throws Exception{
        var f=fixture();var c=account();
        assertEquals(404,c.send("GET",recommended(f),null,null,false).statusCode());
        var positions=data(f.captain().send("GET","/me/teams/"+f.source().team()+"/recommendation-positions",null,null,false),200);assertEquals("DEV",positions.at("/items/0/code").asText());
        assertEquals(403,c.send("GET","/me/recommendations/positions?categoryCode=ESPORTS",null,null,false).statusCode());
        db.update("UPDATE competition_revisions SET category_code='ESPORTS' WHERE id=?",f.source().revision());assertEquals(403,f.captain().send("GET",recommended(f),null,null,false).statusCode());
    }
    Map<String,Boolean> sharing(boolean project){return Map.of("PROJECT",project,"POSITION",false,"LEVEL",false,"TIME",false,"VENUE",false);}
    @Test void sportsUseIndependentVenueAndPublicAnyRulesWithoutReadingPrivateLevel()throws Exception{
        var f=fixture();var c=account();flags(c,true,true);
        db.update("UPDATE competition_revisions SET category_code='SPORTS' WHERE id=?",f.source().revision());
        long sport=insert("INSERT INTO matching_sports(code,name,enabled,version,created_at,updated_at) VALUES(?,'合成运动',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))","T"+key().replace("-",""));sports.add(sport);
        long city=insert("INSERT INTO matching_cities(region_name,city_name,enabled,version,created_at,updated_at) VALUES(?,'合成城市',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",key());cities.add(city);
        long venue=insert("INSERT INTO matching_sport_venues(city_id,code,name,enabled,version,created_at,updated_at) VALUES(?,'VENUE','合成场地',TRUE,1,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",city);venues.add(venue);
        db.update("INSERT INTO team_submission_sports VALUES(?,?,?,'SYNTHETIC','合成运动')",f.submission(),f.source().team(),sport);
        db.update("INSERT INTO team_submission_position_sport_rules VALUES(?,?,?,'ANY',FALSE)",f.submission(),f.position(),sport);
        db.update("INSERT INTO team_submission_position_sport_levels(submission_id,position_id,sport_id,mode,hard_required) VALUES(?,?,?,'ANY',FALSE)",f.submission(),f.position(),sport);
        db.update("INSERT INTO team_submission_position_time_rules VALUES(?,?,'NOT_REQUIRED',NULL,FALSE)",f.submission(),f.position());
        db.update("INSERT INTO team_submission_sport_venues VALUES(?,?,?,'合成区域','合成城市')",f.submission(),f.source().team(),city);
        db.update("INSERT INTO team_submission_sport_venue_choices VALUES(?,?,?,1,'VENUE','合成场地')",f.submission(),city,venue);
        db.update("INSERT INTO user_sport_preferences VALUES(?,1,'SELECTED',UTC_TIMESTAMP(6))",c.user);db.update("INSERT INTO user_sport_choices VALUES(?,?)",c.user,sport);
        db.update("INSERT INTO user_sport_matching_consents VALUES(?,1,TRUE,UTC_TIMESTAMP(6))",c.user);
        db.update("INSERT INTO user_sport_venue_matching_consents VALUES(?,1,TRUE,UTC_TIMESTAMP(6))",c.user);
        db.update("INSERT INTO user_sport_venue_preferences VALUES(?,?,1,'SELECTED',UTC_TIMESTAMP(6))",c.user,city);
        db.update("INSERT INTO user_sport_venue_choices VALUES(?,?,?)",c.user,city,venue);
        String summary="/me/matching-setup?area=sports";
        var setup=data(c.send("GET",summary,null,null,false),200).get("checks");
        assertEquals(6,setup.size());
        assertEquals("FILLED",setup.at("/0/state").asText());
        assertEquals("SOME_SAVED",setup.at("/3/state").asText());
        assertTrue(setup.at("/3/useForMatching").asBoolean());
        assertFalse(setup.toString().contains("合成"));
        var self=data(c.send("GET","/me/recommendations/positions?categoryCode=SPORTS&scopeId="+f.source().scope(),null,null,false),200);
        assertEquals("RANKED",self.at("/items/0/status").asText());assertEquals(60,self.at("/items/0/score").asInt());
        assertEquals("NEEDS_CONFIRMATION",recommendedPage(f).at("/items/0/status").asText());
        data(c.send("PUT","/me/recommendation-sharing",Map.of("expectedVersion",0,"confirmed",true,"fields",Map.of("PROJECT",true,"POSITION",false,"LEVEL",false,"TIME",false,"VENUE",true)),null,true),200);
        var outward=recommendedPage(f);assertEquals(60,outward.at("/items/0/score").asInt());
        for(String secret:List.of("合成场地","合成运动","venueIds","levelIndex","cityId"))assertFalse(outward.toString().contains(secret));
        db.update("UPDATE matching_sport_venues SET enabled=FALSE WHERE id=?",venue);assertEquals("NEEDS_CONFIRMATION",recommendedPage(f).at("/items/0/status").asText());
        assertEquals("CHECK",data(c.send("GET",summary,null,null,false),200).at("/checks/3/state").asText());
        db.update("UPDATE matching_sport_venues SET enabled=TRUE WHERE id=?",venue);db.update("UPDATE user_sport_venue_preferences SET mode='NONE',version=2 WHERE user_id=?",c.user);db.update("DELETE FROM user_sport_venue_choices WHERE user_id=?",c.user);
        assertEquals("NO_VENUE",data(c.send("GET",summary,null,null,false),200).at("/checks/3/state").asText());
        assertTrue(recommendedPage(f).get("items").isEmpty());
    }
    @Test void sharingDefaultsPrivateIsVersionedAndCannotReenableOnUseRegrant()throws Exception{
        var c=account();String path="/me/recommendation-sharing";var initial=data(c.send("GET",path,null,null,false),200);assertEquals(0,initial.get("version").asInt());
        assertEquals(400,c.send("PUT",path,Map.of("expectedVersion",0,"confirmed",true,"fields",sharing(true)),null,true).statusCode());
        db.update("INSERT INTO user_sport_matching_consents(user_id,version,use_for_matching,updated_at) VALUES(?,1,TRUE,UTC_TIMESTAMP(6))",c.user);
        var saved=data(c.send("PUT",path,Map.of("expectedVersion",0,"confirmed",true,"fields",sharing(true)),null,true),200);assertTrue(saved.at("/fields/PROJECT/effective").asBoolean());
        assertEquals(409,c.send("PUT",path,Map.of("expectedVersion",0,"confirmed",true,"fields",sharing(false)),null,true).statusCode());
        db.update("UPDATE user_sport_matching_consents SET version=3 WHERE user_id=?",c.user);assertFalse(data(c.send("GET",path,null,null,false),200).at("/fields/PROJECT/effective").asBoolean());
        var other=account();assertEquals(0,data(other.send("GET",path,null,null,false),200).get("version").asInt());
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",c.user);assertEquals(403,c.send("PUT",path,Map.of("expectedVersion",1,"confirmed",true,"fields",sharing(true)),null,true).statusCode());
        data(c.send("PUT",path,Map.of("expectedVersion",1,"confirmed",true,"fields",sharing(false)),null,true),200);
    }
}
