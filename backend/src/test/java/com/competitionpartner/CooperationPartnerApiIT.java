package com.competitionpartner;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class CooperationPartnerApiIT extends CooperationWindowApiTestSupport {
    private String path(Fixture f){return "/me/teams/"+f.source().team()+"/cooperation-partners";}
    private long history(Fixture f,long user,Instant start,Instant end){
        return insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at,left_at,end_action,end_reason) VALUES(?,?,?,'MEMBER',?,?,?,?)",f.source().team(),f.source().scope(),user,Timestamp.from(start),end==null?null:Timestamp.from(end),end==null?null:"EXITED",end==null?null:"合成历史");
    }
    @Test void listContainsOnlyOtherIdsAndIsReadOnly()throws Exception{
        var f=fixture();var r=data(f.a().send("GET",path(f),null,null,false),200);
        assertEquals(1,r.get("total").asInt());assertEquals(Long.toString(f.b().user),r.get("items").get(0).get("userId").asText());
        assertEquals(Set.of("userId"),r.get("items").get(0).properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        assertEquals(0,count(f));assertFalse(r.toString().contains("nickname"));assertFalse(r.toString().contains("joinedAt"));
    }
    @Test void directoryUsesOnlyTheCallersPositiveOverlapsWithoutReadingReviews() throws Exception {
        var f = fixture();
        var stranger = account();
        history(f, f.b().user, f.start().plusSeconds(10), f.end());
        var url = "/me/cooperation-partners";
        var result = f.a().send("GET", url+"?size=1", null, null, false);
        assertTrue(result.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        var page = data(result, 200);
        assertEquals(1, page.get("total").asInt());
        var pair = page.get("items").get(0);
        assertEquals(2, pair.size());
        assertEquals(Long.toString(f.source().team()), pair.get("teamId").asText());
        assertEquals(Long.toString(f.b().user), pair.get("userId").asText());
        assertEquals(0, data(stranger.send("GET",url,null,null,false),200).get("total").asInt());
        assertEquals(0, data(f.a().send("GET",url+"?size=1&page=2",null,null,false),200).get("items").size());
        for (String invalid : List.of("?userId=1","?size=51","?page=1&page=2")) {
            assertEquals(400, f.a().send("GET",url+invalid,null,null,false).statusCode());
        }
        assertEquals(0, count(f));
    }
    @Test void departedCallerCanFindPastOverlapButNotLaterUnrelatedMember()throws Exception{
        var f=fixture();db.update("UPDATE team_memberships SET left_at=?,end_action='EXITED',end_reason='合成离队' WHERE id=?",Timestamp.from(f.end()),f.source().membership());
        db.update("DELETE FROM active_memberships WHERE user_id=? AND team_id=?",f.a().user,f.source().team());
        var later=account();history(f,later.user,f.end().plusSeconds(1),null);
        var r=data(f.a().send("GET",path(f),null,null,false),200);assertEquals(1,r.get("total").asInt());assertEquals(Long.toString(f.b().user),r.get("items").get(0).get("userId").asText());
        assertEquals(404,f.a().send("GET","/me/teams/"+f.source().team()+"/members",null,null,false).statusCode());
    }
    @Test void rejoiningIsDeduplicatedAndPagingIsStable()throws Exception{
        var f=fixture();history(f,f.b().user,f.start().plusSeconds(10),f.end());var c=account();history(f,c.user,f.start(),null);
        var one=data(f.a().send("GET",path(f)+"?page=1&size=1",null,null,false),200);
        var two=data(f.a().send("GET",path(f)+"?page=2&size=1",null,null,false),200);
        var last=data(f.a().send("GET",path(f)+"?page=3&size=1",null,null,false),200);
        assertEquals(2,one.get("total").asInt());assertEquals(2,two.get("total").asInt());assertEquals(0,last.get("items").size());
        assertEquals(Long.toString(Math.min(f.b().user,c.user)),one.get("items").get(0).get("userId").asText());
        assertEquals(Long.toString(Math.max(f.b().user,c.user)),two.get("items").get(0).get("userId").asText());
    }
    @Test void exactEndpointAndZeroDurationDoNotCountButOneMicrosecondDoes()throws Exception{
        var f=fixture();var end=f.end();
        db.update("UPDATE team_memberships SET left_at=?,end_action='EXITED',end_reason='合成结束' WHERE id=?",Timestamp.from(end),f.source().membership());
        db.update("UPDATE team_memberships SET joined_at=? WHERE id=?",Timestamp.from(end),f.second());
        assertEquals(0,data(f.a().send("GET",path(f),null,null,false),200).get("total").asInt());
        db.update("UPDATE team_memberships SET joined_at=? WHERE id=?",Timestamp.from(end.minusNanos(1000)),f.second());
        assertEquals(1,data(f.a().send("GET",path(f),null,null,false),200).get("total").asInt());
        db.update("UPDATE team_memberships SET joined_at=left_at WHERE id=?",f.source().membership());
        assertEquals(0,data(f.a().send("GET",path(f),null,null,false),200).get("total").asInt());
    }
    @Test void futureHistoryCannotCreateAnOverlapAndSoloHistoryIsEmpty()throws Exception{
        var f=fixture();db.update("UPDATE team_memberships SET joined_at=UTC_TIMESTAMP(6)+INTERVAL 1 DAY WHERE id=?",f.second());
        assertEquals(0,data(f.a().send("GET",path(f),null,null,false),200).get("total").asInt());
        var single=source(f.a(),"TECHNOLOGY",false);
        assertEquals(0,data(f.a().send("GET","/me/teams/"+single.team()+"/cooperation-partners",null,null,false),200).get("total").asInt());
    }
    @Test void archiveCompletedTeamAndBlockDoNotEraseCooperation()throws Exception{
        var f=fixture();end(f.source());db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",f.source().scope());
        db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,UTC_TIMESTAMP(6))",f.a().user,f.b().user);
        assertEquals(1,data(f.a().send("GET",path(f),null,null,false),200).get("total").asInt());
    }
    @Test void outsiderAdminGuestAndDisabledUserCannotRead()throws Exception{
        var f=fixture();var c=account();db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",c.user);
        data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
        assertEquals(404,c.send("GET",path(f),null,null,false).statusCode());
        var guest=new Client();guest.token();assertEquals(401,guest.send("GET",path(f),null,null,false).statusCode());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",f.a().user);assertEquals(401,f.a().send("GET",path(f),null,null,false).statusCode());
    }
    @Test void parametersAreStrictAndNoActorSpoofingIsAccepted()throws Exception{
        var f=fixture();for(String query:List.of("?page=0","?size=51","?page=1000001","?page=1&page=2","?ownerId=1","?size=1e2","?page=9223372036854775808"))assertEquals(400,f.a().send("GET",path(f)+query,null,null,false).statusCode());
        assertEquals(400,f.a().send("GET","/me/teams/9223372036854775808/cooperation-partners",null,null,false).statusCode());
        assertEquals(404,f.a().send("GET","/me/teams/9223372036854775807/cooperation-partners",null,null,false).statusCode());
    }
    @Test void shortOverlapIsListedWithoutClaimingWindowReadiness()throws Exception{
        var f=fixture();db.update("UPDATE team_memberships SET joined_at=UTC_TIMESTAMP(6)-INTERVAL 1 HOUR WHERE team_id=?",f.source().team());
        db.update("UPDATE competition_revisions SET ends_at=NULL WHERE id=?",f.source().revision());
        assertEquals(1,data(f.a().send("GET",path(f),null,null,false),200).get("total").asInt());
        assertEquals(409,f.a().send("POST",url(f,f.b().user),body(),key(),true).statusCode());assertEquals(0,count(f));
    }
}
