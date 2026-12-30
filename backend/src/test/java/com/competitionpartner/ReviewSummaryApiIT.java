package com.competitionpartner;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.sql.Timestamp;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;

@GovernanceIntegration
class ReviewSummaryApiIT extends ReviewAppealAccessTestSupport {
    String setting="/me/review-summary";
    JsonNode profile(Client owner,long version,boolean enabled)throws Exception{
        return data(owner.send("POST","/me/resume-publication",Map.of("expectedVersion",version,
            "publicName","合成汇总页","enabled",enabled,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",enabled),key(),true),200);
    }
    Map<String,Object> consent(long v,long source,boolean enabled){
        return Map.of("expectedVersion",v,"expectedSourceVersion",source,"enabled",enabled,"confirmed",true);
    }
    String review(Fixture f,Client author){return "/me/teams/"+f.source().team()+"/reviews/"+(author==f.a()?f.b().user:f.a().user);}
    JsonNode page(Client guest,String id)throws Exception{return data(guest.send("GET","/resumes/"+id,null,null,false),200);}
    void record(Fixture f,Client author)throws Exception{
        var score=Map.of("policyVersion","P10_V1","confirmed",true,"scores",Map.of("completion",5,"communication",4,
            "punctuality",3,"collaboration",2,"responsibility",1),"explanation","绝不公开的合成说明");
        data(author.send("POST",review(f,author),score,key(),true),200);
    }
    Fixture add(Client author,Client owner,Fixture sameTeam)throws Exception {
        var source=sameTeam==null?source(author,"TECHNOLOGY",false):sameTeam.source();
        var start=Instant.now().minus(Duration.ofDays(12));var end=Instant.now().minus(Duration.ofDays(3));
        db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",Timestamp.from(start),source.team());
        long second=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(?,?,?,'MEMBER',?)",
            source.team(),source.scope(),sameTeam==null?owner.user:author.user,Timestamp.from(start));
        db.update("UPDATE competition_revisions SET ends_at=? WHERE id=?",Timestamp.from(end),source.revision());
        var f=new Fixture(author,owner,source,second,start,end);
        data(author.send("POST",url(f,owner.user),body(),key(),true),200);
        record(f,author);
        data(author.send("POST",review(f,author)+"/score-sharing",Map.of("policyVersion","RECIPIENT_SCORES_V1",
            "expectedVersion",0,"allowScores",true,"confirmed",true),key(),true),200);
        data(author.send("PUT",review(f,author)+"/summary-consent",consent(0,1,true),null,true),200);
        return f;
    }
    @AfterEach void cleanSummary(){
        for(long id:users){
            db.update("DELETE FROM review_summary_grants WHERE reviewer_id=?",id);
            db.update("DELETE FROM review_summary_preferences WHERE owner_id=?",id);
        }
    }
    @Test void reviewersAndTeamsMustIndependentlyReachTheirMinimums() throws Exception {
        var owner = account();
        var guest = new Client();
        String id = profile(owner, 0, true).get("publicId").asText();
        data(owner.send("PUT", setting, consent(0, 1, true), null, true), 200);

        var first = add(account(), owner, null);
        db.update("UPDATE team_revisions SET capacity=4 WHERE team_id=?", first.source().team());
        var second = add(account(), owner, first);
        var third = add(account(), owner, first);
        for (var fixture : List.of(first, second, third)) record(fixture, owner);
        // 三名评价者却只有一支团队，不能显示任何均值或样本数。
        var oneTeam = page(guest, id).get("reviewSummary");
        assertEquals("INSUFFICIENT", oneTeam.get("state").asText());
        assertEquals(1, oneTeam.size());

        var anotherTeam = add(first.a(), owner, null);
        record(anotherTeam, owner);
        var both = page(guest, id).get("reviewSummary");
        assertEquals("AVAILABLE", both.get("state").asText());
        assertEquals(4, both.get("samples").asInt());
        assertEquals(3, both.get("reviewers").asInt());
        assertEquals(2, both.get("teams").asInt());

        // 三份有效评分来自两支团队，但只剩两名不同队友。
        data(third.a().send("PUT", review(third, third.a())+"/summary-consent",
            consent(1, 1, false), null, true), 200);
        var twoReviewers = page(guest, id).get("reviewSummary");
        assertEquals("INSUFFICIENT", twoReviewers.get("state").asText());
        assertEquals(1, twoReviewers.size());

        // 重新授权后恢复样本。单纯申诉不隐藏，审核员正式停止展示时立即重新核对门槛。
        data(third.a().send("PUT", review(third, third.a())+"/summary-consent",
            consent(2, 1, true), null, true), 200);
        var appeal = submitAfterSharing(anotherTeam);
        authorize(appeal);
        var moderator = reviewer("MODERATOR");
        data(moderator.send("POST", task(appeal)+"/claim", claimBody(), key(), true), 200);
        assertEquals(4, page(guest, id).at("/reviewSummary/samples").asInt());
        data(moderator.send("POST", task(appeal)+"/decision", Map.of(
            "policyVersion", "REVIEW_APPEAL_DECISION_V1", "outcome", "HIDE_RECEIVED",
            "explanation", "合成测试停止该方向的展示", "confirmed", true), key(), true), 200);
        var hidden = page(guest, id).get("reviewSummary");
        assertEquals("INSUFFICIENT", hidden.get("state").asText());
        assertEquals(1, hidden.size());
    }

    @Test void publicMinimumsDelayAndRevocationsNeverDisclosePrivateFacts()throws Exception{
        var owner=account();var guest=new Client();
        assertEquals(409,owner.send("PUT",setting,consent(0,0,true),null,true).statusCode());
        String id=profile(owner,0,true).get("publicId").asText();
        assertFalse(page(guest,id).has("reviewSummary"));
        var a=add(account(),owner,null);record(a,owner);
        var b=add(account(),owner,a);record(b,owner);
        var c=add(account(),owner,null);
        String authorPath=review(a,a.a())+"/summary-consent";
        assertEquals(404,owner.send("GET",authorPath,null,null,false).statusCode());
        assertEquals(403,a.a().send("PUT",authorPath,consent(1,1,false),null,false).statusCode());
        assertEquals(409,a.a().send("PUT",authorPath,consent(0,1,false),null,true).statusCode());
        assertFalse(page(guest,id).has("reviewSummary"));
        data(owner.send("PUT",setting,consent(0,1,true),null,true),200);
        var small=page(guest,id).get("reviewSummary");
        assertEquals("INSUFFICIENT",small.get("state").asText());assertEquals(1,small.size());
        record(c,owner);
        var ready=page(guest,id).get("reviewSummary");
        assertEquals(3,ready.get("reviewers").asInt());assertEquals(2,ready.get("teams").asInt());
        if(LocalBrowserCheck.enabled()){
            LocalBrowserCheck.run(db,port,"summary",Map.of("id",id,"owner",owner.email,"password",password));
        }
        var means = new HashMap<String, Double>();
        for (var dimension : ready.get("means")) {
            means.put(dimension.get("dimension").asText(), dimension.get("average").asDouble());
        }
        assertEquals(5, ready.get("means").size());
        assertEquals(Map.of("COMPLETION", 5.0, "COMMUNICATION", 4.0, "PUNCTUALITY", 3.0,
            "COLLABORATION", 2.0, "RESPONSIBILITY", 1.0), means);
        assertFalse(ready.toString().matches(".*(teamId|userId|reviewerId|explanation|合成说明|submittedAt).*"));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM review_score_disclosures WHERE reviewee_id=?",Integer.class,owner.user));
        data(a.a().send("PUT",authorPath,consent(1,1,false),null,true),200);
        assertEquals(1,page(guest,id).get("reviewSummary").size());
        data(a.a().send("PUT",authorPath,consent(2,1,true),null,true),200);
        for(long v:List.of(1L,2L))data(a.a().send("POST",review(a,a.a())+"/score-sharing",
            Map.of("policyVersion","RECIPIENT_SCORES_V1","expectedVersion",v,"allowScores",v==2,"confirmed",true),key(),true),200);
        assertFalse(data(a.a().send("GET",authorPath,null,null,false),200).get("enabled").asBoolean());
        assertEquals(1,page(guest,id).get("reviewSummary").size());
        profile(owner,1,false);profile(owner,2,true);
        assertFalse(page(guest,id).has("reviewSummary"));
    }
}
