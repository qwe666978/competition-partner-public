package com.competitionpartner;

import java.util.*;
import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic history only; all submissions and authentication use real HTTP/MySQL. */
abstract class ReviewAppealAccessTestSupport extends CooperationWindowApiTestSupport {
    record Case(Fixture f,String id) {}
    String root(Case c){return "/me/teams/"+c.f.source().team()+"/received-reviews/"+c.f.a().user+"/appeal";}
    String own(Case c){return root(c)+"/review-authorization";}
    String task(Case c){return "/admin/review-appeal-tasks/"+c.id;}
    Map<String,Object> grant(long version,boolean allowed){return new LinkedHashMap<>(Map.of("policyVersion","REVIEW_APPEAL_ACCESS_V1","expectedVersion",version,"allowReview",allowed,"confirmed",true));}
    Map<String,Object> claimBody(){return Map.of("policyVersion","REVIEW_APPEAL_ACCESS_V1","confirmed",true);}
    Client reviewer(String role)throws Exception{var c=account();promote(c,role);return c;}
    void promote(Client c,String role)throws Exception{
        db.update("INSERT INTO user_roles(user_id,role) VALUES(?,?)",c.user,role);
        data(c.send("POST","/auth/login",Map.of("email",c.email,"password",password),null,true),200);c.token();
    }
    Case submitted()throws Exception{
        return submitted(fixture());
    }
    Case submitted(Fixture f)throws Exception{
        data(f.a().send("POST",url(f,f.b().user),Map.of("policyVersion","P10_V1","confirmed",true),key(),true),200);
        var score=Map.of("policyVersion","P10_V1","confirmed",true,"scores",Map.of("completion",1,"communication",2,"punctuality",3,"collaboration",4,"responsibility",5),"explanation","合成作者私有事实说明：禁止审核读取");
        data(f.a().send("POST","/me/teams/"+f.source().team()+"/reviews/"+f.b().user,score,key(),true),200);
        data(f.b().send("POST","/me/teams/"+f.source().team()+"/reviews/"+f.a().user,score,key(),true),200);
        data(f.a().send("POST","/me/teams/"+f.source().team()+"/reviews/"+f.b().user+"/score-sharing",Map.of("policyVersion","RECIPIENT_SCORES_V1","expectedVersion",0,"allowScores",true,"confirmed",true),key(),true),200);
        return submitAfterSharing(f);
    }
    Case submitAfterSharing(Fixture f)throws Exception{
        var c=new Case(f,"");data(f.b().send("GET",root(c).replace("/appeal",""),null,null,false),200);
        var r=data(f.b().send("POST",root(c),Map.of("policyVersion","REVIEW_APPEAL_SUBMIT_V1","confirmed",true,"reason","合成私有申诉理由"),key(),true),200);
        return new Case(f,r.get("id").asText());
    }
    void authorize(Case c)throws Exception{data(c.f.b().send("POST",own(c),grant(0,true),key(),true),200);}
    @AfterEach void cleanupAccess(){
        for(var s:sources){
            db.update("DELETE n FROM notifications n JOIN review_appeals a ON a.id=n.review_appeal_id WHERE a.team_id=?",s.team());
            for(String table:List.of("review_appeal_decision_audit","review_appeal_decision_commands","review_appeal_decisions","review_appeal_access_audit","review_appeal_claim_commands","review_appeal_assignments","review_appeal_authorizations"))
                db.update("DELETE t FROM "+table+" t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=?",s.team());
            for(String table:List.of("review_appeals","review_score_disclosures","review_score_sharing_commands","review_score_sharing","review_scores","collaboration_reviews"))
                db.update("DELETE FROM "+table+" WHERE team_id=?",s.team());
        }
        for(long user:users)db.update("DELETE FROM business_idempotency WHERE actor_user_id=? AND operation IN ('PRIVATE_REVIEW_SUBMIT','REVIEW_APPEAL_SUBMIT','REVIEW_APPEAL_AUTH')",user);
    }
}
