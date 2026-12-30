package com.competitionpartner;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic users and sources in the isolated MySQL instance. All saves go through the real API. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.esports.enabled=true","app.auth-rate-limit.registrations-per-minute=1000",
    "app.auth-rate-limit.logins-per-minute=1000","app.teams.actions-per-minute=1000",
    "app.team-matching-draft.reads-per-minute=1000","app.team-schedule-draft.reads-per-minute=1000",
    "app.recommendations.reads-per-minute=1000","app.game-catalog.writes-per-minute=1000"})
class EsportsWorkspaceIT extends TeamGameRegionDraftApiIT {
    String adminPath(){return "/admin/matching-games/"+parentGame+"/competition-options";}
    String job(long team){return "/me/teams/"+team+"/game-jobs";}
    static final String PERMISSIONS="/me/game-permissions", PROFILES="/me/game-profiles";
    long createOption(Client admin,String code,String kind)throws Exception {
        var payload=Map.of("code",code,"kind",kind,"name","合成"+code,"reason","仅用于隔离测试",
            "tiers",kind.equals("ROLE")?List.of():List.of("一级","二级","三级","四级","五级"));
        return data(admin.send("POST",adminPath(),payload,true,null)).get("id").asLong();
    }
    Map<String,Object> change(long version,boolean on) {
        return Map.of("enabled",on,"expectedVersion",version,"reason","合成词典操作");
    }
    void toggle(Client admin,String kind,long id,long version,boolean on)throws Exception {
        data(admin.send("PUT",adminPath()+"/"+kind+"/"+id,change(version,on),true,null));
    }
    Map<String,Object> requirement(long role,long season) {
        return Map.of("expectedVersion",3,"roleMode","SELECTED","roleId",""+role,"requiredRole",true,
            "seasonId",""+season,"minTier",2,"maxTier",4,"targetTier",3);
    }
    Map<String,Object> player(long version,long role,long season,int tier) {
        return Map.of("expectedVersion",version,"roleMode","SELECTED","roleIds",List.of(""+role),
            "seasonId",""+season,"tier",tier,"confirmed",true);
    }
    void select(Client user,long region)throws Exception {
        for(var row:List.of(List.of("/me/game-preference","gameIds",""+parentGame),
                List.of("/me/game-platform-preferences/"+parentGame,"platformIds",""+parentPlatform),
                List.of("/me/game-region-preferences/"+parentPlatform,"regionIds",""+region))) {
            data(user.send("PUT",row.get(0),Map.of("expectedVersion",0,"mode","SELECTED",row.get(1),List.of(row.get(2))),true,null));
        }
        for(String item:List.of("game","game-platform","game-region")) data(user.send("PUT","/me/"+item+"-matching-consent",
            Map.of("expectedVersion",0,"useForMatching",true),true,null));
        db.update("UPDATE user_profiles SET discoverable=TRUE,team_invitations_enabled=TRUE WHERE user_id=?",user.user);
        db.update("INSERT INTO user_matching_consents(user_id,version,use_skills,use_common_time,use_goals,use_preferences,display_skills,display_common_time,display_goals,display_preferences,updated_at) VALUES(?,1,FALSE,TRUE,TRUE,TRUE,FALSE,TRUE,TRUE,TRUE,UTC_TIMESTAMP(6))",user.user);
        for(var tag:List.of(List.of("GOAL","LEARNING"),List.of("COOPERATION","ASYNC")))
            db.update("INSERT INTO user_preference_tags(user_id,kind,code) VALUES(?,?,?)",user.user,tag.get(0),tag.get(1));
    }
    Map<String,Object> grants(long version,boolean share) {
        return grants(version,share,1L);
    }
    Map<String,Object> grants(long version,boolean share,long regionVersion) {
        var fields=new HashMap<String,Object>();
        for(String key:List.of("GAME","PLATFORM","REGION","ROLE","RANK","TIME","GOAL","COMMUNICATION")) {
            long source = switch(key) {
                case "REGION" -> regionVersion;
                case "RANK", "ROLE" -> 0L;
                default -> 1L;
            };
            fields.put(key,Map.of("use",true,"share",share,"expectedSourceVersion",source));
        }
        return Map.of("expectedVersion",version,"fields",fields,"confirmed",true);
    }
    JsonNode own(Client user)throws Exception {
        return data(user.send("GET","/me/recommendations/positions?categoryCode=ESPORTS&scopeId="+scope,null,false,null)).get("items");
    }
    @Test void onlyOneSeasonCanBeEnabledAndAdminRoleIsRequired()throws Exception {
        var admin=account("ADMIN");var user=account();
        assertEquals(403,user.send("GET",adminPath(),null,false,null).statusCode());
        long a=createOption(admin,"WINTER","SEASON"),b=createOption(admin,"SPRING","SEASON");
        var pool=Executors.newFixedThreadPool(2);
        try {
            var x=pool.submit(()->admin.send("PUT",adminPath()+"/SEASON/"+a,change(1,true),true,null).statusCode());
            var y=pool.submit(()->admin.send("PUT",adminPath()+"/SEASON/"+b,change(1,true),true,null).statusCode());
            var codes=new ArrayList<>(List.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS)));
            Collections.sort(codes);assertEquals(List.of(200,409),codes);
        } finally {pool.shutdownNow();}
        var options=data(user.send("GET",adminPath().substring(6),null,false,null));
        assertEquals(1,options.get("seasons").size());
        assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM esports_catalog_changes WHERE game_id=?",Integer.class,parentGame));
    }

    @Test void publishedJobsRequireCurrentScaleDualConsentAndExactProfile()throws Exception {
        var admin=account("ADMIN");var captain=account();var user=account();
        long role=createOption(admin,"ROLE_A","ROLE"),season=createOption(admin,"S1","SEASON");
        toggle(admin,"ROLE",role,1,true);toggle(admin,"SEASON",season,1,true);
        long team=prepared(captain),r=region();
        data(captain.send("PUT",path(team),regionBody(2,r),true,key()));
        assertEquals(404,user.send("GET",job(team),null,false,null).statusCode());
        var action=job(team)+"/DEV";var k=key();
        var receipt=data(captain.send("PUT",action,requirement(role,season),true,k));
        assertEquals(receipt,data(captain.send("PUT",action,requirement(role,season),true,k)));
        assertEquals(409,captain.send("PUT",path(team),regionBody(4,null),true,key()).statusCode());
        var preview=data(captain.send("GET","/me/teams/"+team+"/recruitment-draft/preview",null,false,null));
        assertEquals("合成S1",preview.at("/positions/0/esportsRequirement/season").asText());
        assertEquals("SELECTED",preview.at("/gameRegionRequirement/mode").asText());
        long sub=submitAt(captain,team,4).get("id").asLong();
        assertEquals("合成S1",snapshot(captain,team,sub).at("/positions/0/esportsRequirement/season").asText());
        approve(account("MODERATOR"),sub);
        var published=data(user.send("GET","/teams/"+team,null,false,null));
        assertEquals("合成S1",published.at("/positions/0/esportsRequirement/season").asText());
        assertFalse(published.at("/gameContext/regionName").asText().isBlank());
        assertFalse(published.toString().contains("tierName"));
        assertEquals(400,user.send("GET",PERMISSIONS+"?userId="+captain.user,null,false,null).statusCode());
        long position=db.queryForObject("SELECT id FROM team_positions WHERE team_id=? AND code='DEV'",Long.class,team);
        db.update("INSERT INTO team_submission_position_time_rules VALUES(?,?,'NOT_REQUIRED',NULL,FALSE)",sub,position);
        for(var tag:List.of(List.of("GOAL","LEARNING"),List.of("COOPERATION","ASYNC")))
            db.update("INSERT INTO team_submission_matching_tags VALUES(?,?,?,?)",sub,team,tag.get(0),tag.get(1));
        select(user,r);
        String p=PROFILES+"/"+r;
        assertEquals(403,user.send("PUT",p,player(0,role,season,4),false,null).statusCode());
        assertEquals("四级",data(user.send("PUT",p,player(0,role,season,4),true,null)).get("tierName").asText());
        assertEquals(409,user.send("PUT",p,player(0,role,season,1),true,null).statusCode());
        assertEquals(0,data(captain.send("GET",PROFILES,null,false,null)).size());
        assertEquals("NEEDS_CONFIRMATION",own(user).at("/0/status").asText());
        assertEquals(0,data(user.send("GET",PERMISSIONS,null,false,null)).get("version").asLong());
        String scan="/me/matches/positions?categoryCode=ESPORTS";
        var first=data(user.send("GET",scan,null,false,null));
        assertTrue(first.get("items").size()>0);assertEquals(7,first.at("/items/0/preview").size());
        assertFalse(first.toString().contains("四级"));assertFalse(first.toString().contains("合成S1"));
        assertTrue(data(user.send("GET","/me/matches/positions",null,false,null)).get("items").isEmpty());
        var reminder="/me/reminders";
        data(user.send("PUT",reminder,Map.of("expectedVersion",0,"deadline",false,"review",false,"matching",true,"confirmed",true),true,null));
        assertEquals(0,data(user.send("POST",reminder+"/check",Map.of("expectedVersion",1),true,null)).get("created").asInt());
        data(user.send("PUT",PERMISSIONS,grants(0,false),true,null));
        String summary="/me/matching-setup?area=esports";
        var checks=data(user.send("GET",summary,null,false,null)).get("checks");
        assertEquals(8,checks.size());
        assertEquals("RANK",checks.at("/4/field").asText());
        for(int i=0;i<5;i++){
            assertTrue(checks.get(i).get("useForMatching").asBoolean(),checks.toString());
            assertTrue(List.of("FILLED","SOME_SAVED").contains(checks.get(i).get("state").asText()));
        }
        assertFalse(checks.toString().matches(".*(合成|四级|userId|regionId|seasonId|roleId|tierName).*"));
        assertEquals("SELECT_REGION",data(captain.send("GET",summary,null,false,null)).at("/checks/4/state").asText());
        var ranked=own(user).get(0);
        assertEquals(95,ranked.get("score").asInt(),ranked.toString());
        assertEquals(5,ranked.get("parts").size());assertTrue(ranked.get("reasons").size()<=3);
        db.update("UPDATE user_reminder_settings SET last_checked_at=NULL WHERE user_id=?",user.user);
        assertEquals(1,data(user.send("POST",reminder+"/check",Map.of("expectedVersion",1),true,null)).get("created").asInt());
        var notice=data(user.send("GET","/notifications",null,false,null)).at("/items/0");
        assertEquals("MATCH_REMINDER",notice.get("kind").asText());
        assertTrue(notice.toString().contains("categoryCode=ESPORTS&scopeId="+scope));
        assertFalse(notice.toString().contains("合成S1"));
        db.update("UPDATE user_reminder_settings SET last_checked_at=NULL WHERE user_id=?",user.user);
        assertEquals(0,data(user.send("POST",reminder+"/check",Map.of("expectedVersion",1),true,null)).get("created").asInt());
        String candidates="/me/teams/"+team+"/recommendations/DEV?expectedRecruitmentVersion=5&candidateId="+user.user;
        assertTrue(data(captain.send("GET",candidates,null,false,null)).at("/items/0/score").isNull());
        data(user.send("PUT",PERMISSIONS,grants(1,true),true,null));
        var shared=data(captain.send("GET",candidates,null,false,null)).at("/items/0");
        assertEquals(95,shared.get("score").asInt(),shared.toString());
        assertFalse(shared.toString().matches(".*(四级|合成S1|合成ROLE_A|tierName|roleIds).*"));
        if(LocalBrowserCheck.enabled()){
            var fixtures=new HashMap<String,Object>();
            for(var entry:Map.of("admin",admin,"player",user,"captain",captain).entrySet()){
                fixtures.put(entry.getKey(),db.queryForObject("SELECT email_normalized FROM users WHERE id=?",
                    String.class,entry.getValue().user));
            }
            fixtures.putAll(Map.of("game",parentGame,"scope",scope,"team",team,"candidate",user.user,"password",PASSWORD));
            LocalBrowserCheck.run(db,port,"esports",fixtures);
        }
        // 浏览器流程还会撤销单项摘要。后续验证应明确区分授权表版本与区服授权来源版本。
        long consentVersion = LocalBrowserCheck.enabled() ? 3L : 2L;
        var permissions = data(user.send("GET", PERMISSIONS, null, false, null));
        assertEquals(consentVersion, permissions.get("version").asLong());
        assertTrue(permissions.at("/fields/RANK/use").asBoolean());
        assertEquals(!LocalBrowserCheck.enabled(), permissions.at("/fields/RANK/share").asBoolean());
        data(user.send("PUT",p,player(1,role,season,1),true,null));
        assertTrue(own(user).isEmpty());
        assertTrue(data(user.send("GET",scan,null,false,null)).get("items").isEmpty());
        data(user.send("PUT",p,player(2,role,season,2),true,null));
        assertEquals(95,own(user).at("/0/score").asInt());
        for(int v=1;v<=2;v++) data(user.send("PUT","/me/game-region-matching-consent",
            Map.of("expectedVersion",v,"useForMatching",v==2),true,null));
        assertFalse(data(user.send("GET",PERMISSIONS,null,false,null)).at("/fields/REGION/use").asBoolean());
        assertFalse(data(user.send("GET",summary,null,false,null)).at("/checks/2/useForMatching").asBoolean());
        assertEquals("NEEDS_CONFIRMATION",own(user).at("/0/status").asText());
        assertEquals(409,user.send("PUT",PERMISSIONS,grants(consentVersion,true),true,null).statusCode());
        var fresh=data(user.send("GET",PERMISSIONS,null,false,null));
        assertEquals(consentVersion,fresh.get("version").asLong());
        assertEquals(3,fresh.at("/fields/REGION/sourceVersion").asLong());
        assertFalse(fresh.at("/fields/REGION/use").asBoolean());
        data(user.send("PUT",PERMISSIONS,grants(consentVersion,true,3),true,null));
        toggle(admin,"SEASON",season,2,false);
        assertEquals("CHECK",data(user.send("GET",summary,null,false,null)).at("/checks/4/state").asText());
        long next=createOption(admin,"S2","SEASON");toggle(admin,"SEASON",next,1,true);
        assertEquals("NEEDS_CONFIRMATION",own(user).at("/0/status").asText());
        var old=data(user.send("GET",PROFILES,null,false,null)).get(0);
        assertFalse(old.get("current").asBoolean());assertEquals("合成S1",old.get("season").asText());
        assertEquals(409,user.send("PUT",p,player(3,role,season,3),true,null).statusCode());
        data(user.send("PUT",p,player(3,role,next,3),true,null));
        assertEquals("NEEDS_CONFIRMATION",own(user).at("/0/status").asText());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,team));
    }

    @AfterEach void clearSyntheticEsportsRecords(){
        for(long user:users){
            db.update("DELETE FROM notifications WHERE recipient_id=? AND event_key LIKE 'reminder:%'",user);
            db.update("DELETE FROM user_reminder_settings WHERE user_id=?",user);
        }
        for(long user:users) for(String table:List.of("user_esports_grants","user_esports_permissions","user_esports_roles",
                "user_esports_profiles","user_game_region_matching_consents","user_game_platform_matching_consents",
                "user_game_matching_consents","user_game_region_choices","user_game_region_preferences","user_game_platform_choices",
                "user_game_platform_preferences","user_game_choices","user_game_preferences","user_preference_tags","user_matching_consents"))
            db.update("DELETE FROM "+table+" WHERE user_id=?",user);
        db.update("DELETE t FROM team_submission_matching_tags t JOIN team_recruitment_submissions s ON s.id=t.submission_id WHERE s.scope_id=?",scope);
        db.update("DELETE t FROM team_submission_position_time_rules t JOIN team_recruitment_submissions s ON s.id=t.submission_id WHERE s.scope_id=?",scope);
        db.update("DELETE FROM team_submission_esports WHERE game_id=?",parentGame);
        db.update("DELETE FROM team_esports_requirements WHERE game_id=?",parentGame);
        db.update("DELETE FROM esports_catalog_changes WHERE game_id=?",parentGame);
        db.update("DELETE FROM esports_roles WHERE game_id=?",parentGame);
        db.update("DELETE t FROM esports_tiers t JOIN esports_seasons s ON s.id=t.season_id WHERE s.game_id=?",parentGame);
        db.update("DELETE FROM esports_seasons WHERE game_id=?",parentGame);
    }
}
