package com.competitionpartner;

import com.competitionpartner.modules.review.mapper.CooperationWindowMapper;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.sql.Timestamp;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

abstract class CooperationWindowApiTestSupport extends ExperienceLinkTestSupport {
    @MockitoSpyBean CooperationWindowMapper windows;
    record Fixture(Client a,Client b,Source source,long second,Instant start,Instant end) {}
    Fixture fixture() throws Exception {
        var a=account();var b=account();var s=source(a,"TECHNOLOGY",false);
        var now=Instant.now().truncatedTo(ChronoUnit.MICROS);var start=now.minus(Duration.ofDays(12));var end=now.minus(Duration.ofDays(3));
        db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",Timestamp.from(start),s.team());
        long second=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(?,?,?,'MEMBER',?)",s.team(),s.scope(),b.user,Timestamp.from(start));
        db.update("UPDATE competition_revisions SET ends_at=? WHERE id=?",Timestamp.from(end),s.revision());
        return new Fixture(a,b,s,second,start,end);
    }
    String url(Fixture f,long target){return "/me/teams/"+f.source().team()+"/cooperation-windows/"+target;}
    Map<String,Object> body(){return new LinkedHashMap<>(Map.of("policyVersion","P10_V1","confirmed",true));}
    long count(Fixture f){return db.queryForObject("SELECT COUNT(*) FROM review_cooperation_windows WHERE team_id=?",Long.class,f.source().team());}
    @AfterEach void windowsCleanup(){
        org.mockito.Mockito.reset(windows);
        for(var s:sources)db.update("DELETE FROM review_cooperation_windows WHERE team_id=?",s.team());
        for(long user:users){db.update("DELETE FROM business_idempotency WHERE actor_user_id=? AND operation='REVIEW_WINDOW_PREPARE'",user);db.update("DELETE FROM user_blocks WHERE owner_user_id=? OR target_user_id=?",user,user);}
    }
}
