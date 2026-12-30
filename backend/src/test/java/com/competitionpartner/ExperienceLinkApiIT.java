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

/** Real HTTP/MySQL. SQL seeds synthetic approved sources; no human verification is claimed. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.experiences.reads-per-minute=1000","app.experiences.writes-per-minute=1000"})
class ExperienceLinkApiIT extends ExperienceLinkTestSupport {
    @Test void ownCurrentAndHistoricalCandidatesOnlyAndDomainFiltered()throws Exception{
        var c=account();String id=createId(c);var active=source(c,"TECHNOLOGY",false);source(c,"TECHNOLOGY",true);source(c,"ARTS",true);var other=account();source(other,"TECHNOLOGY",true);
        var page=data(c.send("GET",path(id)+"/team-link-candidates?size=1",null,null,false),200);assertEquals(2,page.get("total").asInt());assertEquals(1,page.get("items").size());assertFalse(page.toString().contains("userId"));assertFalse(page.toString().contains("email"));assertFalse(page.toString().contains("teamName"));assertFalse(page.toString().contains("合成关联团队"));assertTrue(current(c,id).get("association").isNull());
        var linked=associate(c,id,1,active);assertEquals(2,linked.get("version").asInt());assertEquals("SITE_MEMBERSHIP",linked.get("association").get("sourceType").asText());assertEquals(Long.toString(active.scope()),linked.get("association").get("scopeId").asText());assertEquals(1,c.list().get("total").asInt());assertEquals("USER_CLAIM",data(c.send("GET",path(id),null,null,false),200).get("sourceType").asText());
    }
    @Test void archivedEndedSourceCanLinkAndSnapshotSurvivesLaterChanges()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);db.update("UPDATE competition_scopes SET publication_status='ARCHIVED' WHERE id=?",s.scope());var before=associate(c,id,1,s);db.update("UPDATE team_revisions SET name='后续合成名称' WHERE team_id=?",s.team());assertEquals(before,current(c,id));assertFalse(before.get("association").get("leftAtSnapshot").isNull());
    }
    @Test void contentEditPreservesSnapshotButMismatchedDomainRequiresExplicitUnlink()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",false);var association=associate(c,id,1,s).get("association");end(s);data(patch(c,id,2,"新自述",key()),200);assertEquals(association,current(c,id).get("association"));var body=updateBody(3,"另一领域");((Map<String,Object>)body.get("content")).put("categoryCode","ARTS");assertEquals(409,c.send("PATCH",path(id),body,key(),true).statusCode());
        var off=data(c.send("POST",path(id)+"/team-link",command(3,"UNLINK",null),key(),true),200);assertEquals(4,off.get("version").asInt());assertTrue(off.get("association").isNull());assertEquals(association,data(c.send("GET",path(id)+"/revisions/2/team-link",null,null,false),200).get("association"));body.put("expectedVersion",4);data(c.send("PATCH",path(id),body,key(),true),200);
    }
    @Test void otherMembershipAndOtherExperienceRemain404EvenForAdmin()throws Exception{
        var c=account();String id=createId(c);var other=account();var foreign=source(other,"TECHNOLOGY",true);assertEquals(404,c.send("POST",path(id)+"/team-link",command(1,"LINK",Long.toString(foreign.membership())),key(),true).statusCode());db.update("INSERT INTO user_roles VALUES(?,'ADMIN')",other.user);data(other.send("POST","/auth/login",Map.of("email",other.email,"password",password),null,true),200);other.token();for(String suffix:List.of("/team-link","/team-link-candidates","/revisions/1/team-link"))assertEquals(404,other.send("GET",path(id)+suffix,null,null,false).statusCode());assertEquals(404,other.send("POST",path(id)+"/team-link",command(1,"LINK",Long.toString(foreign.membership())),key(),true).statusCode());
    }
    @Test void linkAndUnlinkReceiptsRemainBoundToVersionsAndShareNamespace()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);String k=key();var body=command(1,"LINK",Long.toString(s.membership()));var second=data(c.send("POST",path(id)+"/team-link",body,k,true),200);data(patch(c,id,2,"第三版",key()),200);assertEquals(second,data(c.send("POST",path(id)+"/team-link",body,k,true),200));assertEquals(409,c.send("POST",path(id)+"/team-link",command(2,"LINK",Long.toString(s.membership())),k,true).statusCode());assertEquals(409,patch(c,id,1,"不同操作",k).statusCode());String offKey=key();var offBody=command(3,"UNLINK",null);var fourth=data(c.send("POST",path(id)+"/team-link",offBody,offKey,true),200);data(patch(c,id,4,"第五版",key()),200);assertEquals(fourth,data(c.send("POST",path(id)+"/team-link",offBody,offKey,true),200));
    }
    @Test void staleNoopAndWrongDomainDoNotAppend()throws Exception{
        var c=account();String id=createId(c);var arts=source(c,"ARTS",true);assertEquals(409,c.send("POST",path(id)+"/team-link",command(1,"LINK",Long.toString(arts.membership())),key(),true).statusCode());assertEquals(409,c.send("POST",path(id)+"/team-link",command(1,"UNLINK",null),key(),true).statusCode());var s=source(c,"TECHNOLOGY",true);associate(c,id,1,s);assertEquals(409,c.send("POST",path(id)+"/team-link",command(2,"LINK",Long.toString(s.membership())),key(),true).statusCode());assertEquals(409,c.send("POST",path(id)+"/team-link",command(1,"UNLINK",null),key(),true).statusCode());assertEquals(2,history(c,id).get("total").asInt());
    }
    @Test void csrfStrictFieldsQueriesAndDisabledUserEnforced()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);var body=command(1,"LINK",Long.toString(s.membership()));assertEquals(403,c.send("POST",path(id)+"/team-link",body,key(),false).statusCode());for(String f:List.of("ownerId","scopeId","sourceType","role")){var spoof=new LinkedHashMap<>(body);spoof.put(f,"ADMIN");assertEquals(400,c.send("POST",path(id)+"/team-link",spoof,key(),true).statusCode());}body.put("membershipId",s.membership());assertEquals(400,c.send("POST",path(id)+"/team-link",body,key(),true).statusCode());assertEquals(400,c.send("GET",path(id)+"/team-link-candidates?page=1&page=2",null,null,false).statusCode());assertEquals(400,c.send("GET",path(id)+"/team-link?ownerId=1",null,null,false).statusCode());assertEquals(404,c.send("GET",path(id)+"/revisions/99/team-link",null,null,false).statusCode());var guest=new Client();guest.token();assertEquals(401,guest.send("GET",path(id)+"/team-link",null,null,false).statusCode());db.update("UPDATE users SET status='DISABLED' WHERE id=?",c.user);assertEquals(401,c.send("GET",path(id)+"/team-link",null,null,false).statusCode());
    }
    @Test void insertOrReceiptFailureRollsBackContentLinkPointerAndCanRetry()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);var body=command(1,"LINK",Long.toString(s.membership()));String k=key();doThrow(new IllegalStateException("synthetic link insert failure")).when(links).insert(anyLong(),anyString(),anyLong(),any(),any());assertEquals(500,c.send("POST",path(id)+"/team-link",body,k,true).statusCode());reset(links);assertEquals(1,history(c,id).get("total").asInt());doThrow(new IllegalStateException("synthetic link receipt failure")).when(mapper).saveRevisionReceipt(anyString(),anyString(),anyString(),anyLong());assertEquals(500,c.send("POST",path(id)+"/team-link",body,k,true).statusCode());reset(mapper);assertTrue(current(c,id).get("association").isNull());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM experience_revision_team_links WHERE experience_id=?",Integer.class,id));data(c.send("POST",path(id)+"/team-link",body,k,true),200);
    }
    @Test void contentCopyFailureRollsBackNewVersion()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);associate(c,id,1,s);doThrow(new IllegalStateException("synthetic association copy failure")).when(links).copy(anyString(),anyLong(),anyLong());assertEquals(500,patch(c,id,2,"新版",key()).statusCode());reset(links);assertEquals(2,history(c,id).get("total").asInt());assertEquals(2,current(c,id).get("version").asInt());
    }
    @Test void sqlConstraintsRejectOwnershipAndMembershipSubstitution()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);associate(c,id,1,s);var other=account();var foreign=source(other,"TECHNOLOGY",true);assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experience_revision_team_links SET owner_id=? WHERE experience_id=?",other.user,id));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experience_revision_team_links SET membership_id=? WHERE experience_id=?",foreign.membership(),id));assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE experience_revision_team_links SET source_type='OFFICIAL' WHERE experience_id=?",id));
    }
    @Test void concurrentLinkAndContentEditFromOneVersionHaveOneWinner()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var a=pool.submit(()->{start.await();return c.send("POST",path(id)+"/team-link",command(1,"LINK",Long.toString(s.membership())),key(),true).statusCode();});var b=pool.submit(()->{start.await();return patch(c,id,1,"并发自述",key()).statusCode();});start.countDown();var codes=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(2,history(c,id).get("total").asInt());}finally{pool.shutdownNow();}
    }
    @Test void concurrentSameLinkKeyCreatesOneAssociationVersion()throws Exception{
        var c=account();String id=createId(c);var s=source(c,"TECHNOLOGY",true);String k=key();var body=command(1,"LINK",Long.toString(s.membership()));var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{var a=pool.submit(()->{start.await();return data(c.send("POST",path(id)+"/team-link",body,k,true),200);});var b=pool.submit(()->{start.await();return data(c.send("POST",path(id)+"/team-link",body,k,true),200);});start.countDown();assertEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));assertEquals(2,history(c,id).get("total").asInt());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM experience_revision_team_links WHERE experience_id=?",Integer.class,id));}finally{pool.shutdownNow();}
    }
}
