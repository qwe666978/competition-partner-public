package com.competitionpartner;

import com.competitionpartner.modules.user.mapper.MatchingProfileMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real HTTP/MySQL. Sources are synthetic fixtures, never claims of human review or real competition entry. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.matching-preview.reads-per-minute=1000","app.esports.enabled=false"})
class CaptainDiscoveryApiIT extends ExperienceLinkTestSupport {
    @MockitoSpyBean MatchingProfileMapper detailedProfiles;
    final Map<Long,Long> snapshots=new HashMap<>();
    record Fixture(Client captain,Source source,long submission,long position) {}
    Fixture fixture() throws Exception {
        var captain=account();var reviewer=account();var s=source(captain,"TECHNOLOGY",false);
        db.update("UPDATE competition_revisions SET registration_closes_at=UTC_TIMESTAMP(6)+INTERVAL 2 DAY,source_verified_at=UTC_TIMESTAMP(6) WHERE id=?",s.revision());
        long position=insert("INSERT INTO team_positions(team_id,code,title,target_count) VALUES(?,'DEV','合成岗位',3)",s.team());
        db.update("UPDATE team_memberships SET position_id=? WHERE id=?",position,s.membership());
        long submission=insert("INSERT INTO team_recruitment_submissions(team_id,scope_id,competition_revision_id,submitted_version,submitted_by,name,goal,capacity,recruitment_deadline,cooperation_mode,captain_position_code,created_at,state,claimed_by,claimed_at,review_version,closed_by,closed_at,close_reason) VALUES(?,?,?,2,?,'合成队长发现测试','合成测试',3,UTC_TIMESTAMP(6)+INTERVAL 1 DAY,'ONLINE','DEV',UTC_TIMESTAMP(6),'APPROVED',?,UTC_TIMESTAMP(6),3,?,UTC_TIMESTAMP(6),'合成SQL夹具，非人工审核')",
            s.team(),s.scope(),s.revision(),captain.user,reviewer.user,reviewer.user);
        snapshots.put(s.team(),submission);
        db.update("INSERT INTO team_submission_positions(submission_id,team_id,position_id,code,title,target_count) VALUES(?,?,?,'DEV','合成岗位',3)",submission,s.team(),position);
        db.update("UPDATE teams SET approved_submission_id=?,version=2 WHERE id=?",submission,s.team());
        return new Fixture(captain,s,submission,position);
    }
    void flags(Client candidate,boolean discover,boolean invite){db.update("UPDATE user_profiles SET discoverable=?,team_invitations_enabled=? WHERE user_id=?",discover,invite,candidate.user);}
    String endpoint(Fixture f){return "/me/teams/"+f.source().team()+"/candidate-discovery?positionCode=DEV&expectedRecruitmentVersion=2";}
    JsonNode page(Fixture f)throws Exception{return data(f.captain().send("GET",endpoint(f),null,null,false),200);}
    List<String> ids(JsonNode page){var ids=new ArrayList<String>();for(var item:page.get("items"))ids.add(item.get("userId").asText());return ids;}
    @AfterEach void cleanupDiscovery() {
        reset(detailedProfiles);
        for(long user:users)db.update("DELETE FROM user_blocks WHERE owner_user_id=? OR target_user_id=?",user,user);
        for(var item:snapshots.entrySet()) {
            db.update("UPDATE teams SET approved_submission_id=NULL WHERE id=?",item.getKey());
            db.update("DELETE FROM team_submission_positions WHERE submission_id=?",item.getValue());
            db.update("DELETE FROM team_recruitment_submissions WHERE id=?",item.getValue());
            db.update("UPDATE team_memberships SET position_id=NULL WHERE team_id=?",item.getKey());
            db.update("DELETE FROM team_positions WHERE team_id=?",item.getKey());
        }
        snapshots.clear();
    }
    @Test void bothIndependentOptInsAreRequiredAndRevocationIsImmediate()throws Exception {
        var f=fixture();var candidate=account();assertTrue(ids(page(f)).isEmpty());
        flags(candidate,true,false);assertTrue(ids(page(f)).isEmpty());
        flags(candidate,false,true);assertTrue(ids(page(f)).isEmpty());
        flags(candidate,true,true);assertEquals(List.of(Long.toString(candidate.user)),ids(page(f)));
        flags(candidate,false,true);assertTrue(ids(page(f)).isEmpty());
        flags(candidate,true,false);assertTrue(ids(page(f)).isEmpty());
    }
    @Test void onlyIdsAreProjectedAndNoPrivateTraitsAreReadOrPublished()throws Exception {
        var f=fixture();var candidate=account();flags(candidate,true,true);flags(f.captain(),true,true);
        clearInvocations(detailedProfiles,mapper,links);
        var p=page(f);assertEquals(8,p.size());assertEquals(1,p.get("items").size());assertEquals(1,p.get("items").get(0).size());
        assertEquals(Long.toString(candidate.user),p.at("/items/0/userId").asText());
        assertFalse(p.toString().contains(candidate.email));assertFalse(p.toString().contains("scores"));assertFalse(p.toString().contains("submissionId"));
        verifyNoInteractions(detailedProfiles,mapper,links);
        assertEquals("PRIVATE",db.queryForObject("SELECT visibility FROM user_profiles WHERE user_id=?",String.class,candidate.user));
    }
    @Test void disabledTeenAndEitherDirectionOfBlockAreExcluded()throws Exception {
        var f=fixture();var candidate=account();flags(candidate,true,true);
        db.update("UPDATE users SET age_band='TEEN' WHERE id=?",candidate.user);assertTrue(ids(page(f)).isEmpty());
        db.update("UPDATE users SET age_band='ADULT',status='DISABLED' WHERE id=?",candidate.user);assertTrue(ids(page(f)).isEmpty());
        db.update("UPDATE users SET status='ACTIVE' WHERE id=?",candidate.user);
        db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,UTC_TIMESTAMP(6))",f.captain().user,candidate.user);assertTrue(ids(page(f)).isEmpty());
        db.update("DELETE FROM user_blocks WHERE owner_user_id=?",f.captain().user);
        db.update("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(?,?,UTC_TIMESTAMP(6))",candidate.user,f.captain().user);assertTrue(ids(page(f)).isEmpty());
    }
    @Test void sameScopeMembershipExcludesCandidateWithoutAnAutomaticJoin()throws Exception {
        var f=fixture();var candidate=account();flags(candidate,true,true);assertEquals(1,ids(page(f)).size());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM active_memberships WHERE team_id=?",Integer.class,f.source().team()));
        long membership=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,position_id,role_snapshot,joined_at) VALUES(?,?,?,?,'MEMBER',UTC_TIMESTAMP(6))",f.source().team(),f.source().scope(),candidate.user,f.position());
        db.update("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) VALUES(?,?,?,?)",f.source().scope(),candidate.user,f.source().team(),membership);
        assertTrue(ids(page(f)).isEmpty());
    }
    @Test void notCaptainIncludingAdminHasNoBypassAndBadQueriesDoNotChangeActor()throws Exception {
        var f=fixture();var other=account();
        assertEquals(404,other.send("GET",endpoint(f),null,null,false).statusCode());
        db.update("INSERT INTO user_roles(user_id,role) VALUES(?,'ADMIN')",other.user);
        data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();
        assertEquals(404,other.send("GET",endpoint(f),null,null,false).statusCode());
        for(String suffix:List.of("&actorId="+other.user,"&role=ADMIN","&positionCode=OTHER","&afterUserId=0","&afterUserId=9223372036854775808"))
            assertEquals(400,f.captain().send("GET",endpoint(f)+suffix,null,null,false).statusCode());
        assertEquals(404,f.captain().send("GET",endpoint(f).replace("Version=2","Version=1"),null,null,false).statusCode());
    }
    @Test void publishedSourceOpenTeamAndLiveVacantPositionAreRechecked()throws Exception {
        var f=fixture();var candidate=account();flags(candidate,true,true);
        db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",f.source().scope());
        assertEquals(404,f.captain().send("GET",endpoint(f),null,null,false).statusCode());
        db.update("UPDATE competition_scopes SET publication_status='PUBLISHED' WHERE id=?",f.source().scope());
        db.update("UPDATE team_positions SET retired_at=UTC_TIMESTAMP(6),draft_enabled=FALSE WHERE id=?",f.position());
        assertEquals(404,f.captain().send("GET",endpoint(f),null,null,false).statusCode());
        db.update("UPDATE team_positions SET retired_at=NULL,draft_enabled=TRUE WHERE id=?",f.position());
        db.update("UPDATE teams SET recruitment_status='CLOSED' WHERE id=?",f.source().team());
        assertEquals(404,f.captain().send("GET",endpoint(f),null,null,false).statusCode());
    }
    @Test void pagingIsBoundedStableAndDoesNotPublishCandidateTotals()throws Exception {
        var f=fixture();var expected=new ArrayList<String>();
        for(int i=0;i<21;i++){var candidate=account();flags(candidate,true,true);expected.add(Long.toString(candidate.user));}
        var first=page(f);assertEquals(expected.subList(0,20),ids(first));assertTrue(first.get("hasMore").asBoolean());
        assertEquals(expected.get(19),first.get("nextAfterId").asText());assertFalse(first.has("total"));
        var last=data(f.captain().send("GET",endpoint(f)+"&afterUserId="+first.get("nextAfterId").asText(),null,null,false),200);
        assertEquals(expected.subList(20,21),ids(last));assertFalse(last.get("hasMore").asBoolean());assertTrue(last.get("nextAfterId").isNull());
    }
    @Test void esportsCannotBeReopenedThroughGenericDiscovery()throws Exception {
        var f=fixture();db.update("UPDATE competition_revisions SET category_code='ESPORTS' WHERE id=?",f.source().revision());
        assertEquals(403,f.captain().send("GET",endpoint(f),null,null,false).statusCode());
    }
}
