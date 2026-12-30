package com.competitionpartner;

import com.competitionpartner.modules.resume.mapper.ExperienceLinkMapper;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Synthetic source helpers only; no inherited test cases. */
abstract class ExperienceLinkTestSupport extends ExperienceApiSupport {
    @MockitoSpyBean ExperienceLinkMapper links;
    record Source(long series,long event,long scope,long revision,long team,long membership) {}
    final List<Source> sources=new ArrayList<>();
    long insert(String sql,Object... args){var holder=new GeneratedKeyHolder();db.update(c->{var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);return p;},holder);return holder.getKey().longValue();}
    Source source(Client c,String category,boolean ended){
        long series=insert("INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,?,'合成非真实主办方')",c.user,"合成履历来源-"+key());
        long event=insert("INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'synthetic','合成届次')",series,c.user);
        long scope=insert("INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,c.user);
        long revision=insert("INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status) VALUES(?,?,'合成关联赛事（非真实）',?,'TEAM',2,5,'ONLINE','Asia/Shanghai','APPROVED')",scope,c.user,category);
        db.update("UPDATE competition_scopes SET current_revision_id=?,approved_revision_id=? WHERE id=?",revision,revision,scope);
        long team=insert("INSERT INTO teams(scope_id,captain_id,creation_revision_id,working_revision_id) VALUES(?,?,?,?)",scope,c.user,revision,revision);
        insert("INSERT INTO team_revisions(team_id,name,goal,capacity,recruitment_deadline,eligibility_acknowledged) VALUES(?,'合成关联团队（非真实）','合成目标',3,UTC_TIMESTAMP(6)+INTERVAL 1 DAY,TRUE)",team);
        long membership=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(?,?,?,'CAPTAIN',UTC_TIMESTAMP(6)-INTERVAL 1 DAY)",team,scope,c.user);
        var s=new Source(series,event,scope,revision,team,membership);sources.add(s);
        if(ended)end(s);else db.update("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) VALUES(?,?,?,?)",scope,c.user,team,membership);
        return s;
    }
    void end(Source s){db.update("DELETE FROM active_memberships WHERE team_id=?",s.team());db.update("UPDATE team_memberships SET left_at=UTC_TIMESTAMP(6),end_action='ENDED',end_reason='合成合作结束' WHERE team_id=? AND left_at IS NULL",s.team());db.update("UPDATE teams SET lifecycle='COMPLETED',ended_at=UTC_TIMESTAMP(6),end_reason='合成合作结束',recruitment_status='CLOSED' WHERE id=?",s.team());}
    @AfterEach void sourceCleanup(){reset(links);for(long u:users){cleanupPublicationData(u);db.update("DELETE FROM experiences WHERE owner_id=?",u);}for(var s:sources){db.update("DELETE FROM active_memberships WHERE team_id=?",s.team());db.update("DELETE FROM team_memberships WHERE team_id=?",s.team());db.update("DELETE FROM team_revisions WHERE team_id=?",s.team());db.update("DELETE FROM teams WHERE id=?",s.team());db.update("UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=?",s.scope());db.update("DELETE FROM competition_revisions WHERE scope_id=?",s.scope());db.update("DELETE FROM competition_scopes WHERE id=?",s.scope());db.update("DELETE FROM competition_events WHERE id=?",s.event());db.update("DELETE FROM competition_series WHERE id=?",s.series());}sources.clear();}
    String path(String id){return "/me/experiences/"+id;}
    Map<String,Object> command(long version,String action,String membership){var b=new LinkedHashMap<String,Object>();b.put("expectedVersion",version);b.put("action",action);b.put("membershipId",membership);return b;}
    JsonNode associate(Client c,String id,long version,Source s)throws Exception{return data(c.send("POST",path(id)+"/team-link",command(version,"LINK",Long.toString(s.membership())),key(),true),200);}
    JsonNode current(Client c,String id)throws Exception{return data(c.send("GET",path(id)+"/team-link",null,null,false),200);}
}
