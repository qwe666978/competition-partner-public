package com.competitionpartner;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.sql.Timestamp;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;

@GovernanceIntegration
class ReminderApiIT extends ReviewAppealAccessTestSupport {
    static final String SETTINGS="/me/reminders",CHECK=SETTINGS+"/check";
    Map<String,Object> choices(long v,boolean deadlines,boolean reviews){
        return new HashMap<>(Map.of("expectedVersion",v,"deadline",deadlines,"review",reviews,"matching",false,"confirmed",true));
    }
    Map<String,Object> version(long v){return Map.of("expectedVersion",v);}
    JsonNode save(Client c,long v,boolean d,boolean r)throws Exception{
        return data(c.send("PUT",SETTINGS,choices(v,d,r),null,true),200);
    }
    JsonNode check(Client c,long version)throws Exception{
        return data(c.send("POST",CHECK,version(version),null,true),200);
    }
    void due(Client c){
        db.update("UPDATE user_reminder_settings SET last_checked_at=UTC_TIMESTAMP(6)-INTERVAL 1 HOUR WHERE user_id=?",c.user);
    }
    void favorite(Client c,Source s,int days){
        db.update("INSERT INTO competition_favorites(user_id,scope_id) VALUES(?,?)",c.user,s.scope());
        db.update("UPDATE competition_revisions SET registration_opens_at=?,registration_closes_at=? WHERE id=?",
                Timestamp.from(Instant.now().minus(Duration.ofDays(5))),Timestamp.from(Instant.now().plus(Duration.ofDays(days))),s.revision());
    }
    @AfterEach void cleanupReminders(){
        for(long u:users){
            db.update("DELETE FROM notifications WHERE recipient_id=? AND event_key LIKE 'reminder:%'",u);
            db.update("DELETE FROM user_reminder_settings WHERE user_id=?",u);
            db.update("DELETE FROM competition_favorites WHERE user_id=?",u);
        }
    }

    @Test void optInIsStrictPrivateVersionedAndCanBeRevoked()throws Exception{
        var me=account();var other=account();
        var initial=data(me.send("GET",SETTINGS,null,null,false),200);
        for(String field:List.of("deadline","matching","review","due"))assertFalse(initial.get(field).asBoolean());
        assertEquals(0,check(me,0).get("created").asInt());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM user_reminder_settings WHERE user_id=?",Integer.class,me.user));
        assertEquals(401,new Client().send("GET",SETTINGS,null,null,false).statusCode());
        assertEquals(403,me.send("PUT",SETTINGS,choices(0,true,true),null,false).statusCode());
        var bad=choices(0,true,true);bad.put("matching","true");
        assertEquals(400,me.send("PUT",SETTINGS,bad,null,true).statusCode());
        assertTrue(save(me,0,true,false).get("due").asBoolean());
        assertEquals(1,save(me,0,true,false).get("version").asInt());
        assertEquals(409,me.send("PUT",SETTINGS,choices(0,false,true),null,true).statusCode());
        assertEquals(initial,data(other.send("GET",SETTINGS,null,null,false),200));
        assertEquals(403,me.send("POST",CHECK,version(1),null,false).statusCode());
        assertFalse(save(me,1,false,false).get("due").asBoolean());
        assertEquals(409,me.send("POST",CHECK,version(1),null,true).statusCode());
        assertEquals(0,check(me,2).get("created").asInt());
    }
    @Test void concurrentDeadlineChecksProduceOnePrivateNoticeNoArchivedStoppedOrExpired()throws Exception{
        var c=account();var owner=account();var selected=source(owner,"TECHNOLOGY",false);
        favorite(c,selected,6);
        for(String type:List.of("EXPIRED","TOO_LATE","HIDDEN","STOPPED","ENDED")){
            var s=source(owner,"TECHNOLOGY",false);
            favorite(c,s,"EXPIRED".equals(type)?-1:"TOO_LATE".equals(type)?9:6);
            if(type.equals("HIDDEN"))db.update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=?",s.scope());
            if(type.equals("STOPPED"))db.update("UPDATE competition_revisions SET registration_suspension='SUSPENDED' WHERE id=?",s.revision());
            if(type.equals("ENDED"))db.update("UPDATE competition_revisions SET event_progress='ENDED' WHERE id=?",s.revision());
        }
        save(c,0,true,false);
        var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try{
            Callable<Integer> run=()->{start.await();return check(c,1).get("created").asInt();};
            var first=pool.submit(run);var second=pool.submit(run);
            start.countDown();
            assertEquals(List.of(0,1),List.of(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS)).stream().sorted().toList());
        }finally{pool.shutdownNow();}
        var notices=data(c.send("GET","/notifications",null,null,false),200).get("items");
        assertEquals(1,notices.size());
        assertEquals("DEADLINE_REMINDER",notices.at("/0/kind").asText());
        assertTrue(notices.toString().contains("/competitions/"+selected.scope()));
        assertTrue(data(owner.send("GET","/notifications",null,null,false),200).get("items").isEmpty());
        due(c);assertEquals(0,check(c,1).get("created").asInt());
        assertFalse(check(c,1).at("/settings/due").asBoolean());
    }
    @Test void onlyOpenEligibleAlreadyPreparedWindowNotifies()throws Exception{
        var f=fixture();var c=f.a();
        save(c,0,false,true);
        assertEquals(0,check(c,1).get("created").asInt());assertEquals(0,count(f));
        data(c.send("POST",url(f,f.b().user),body(),key(),true),200);
        due(c);
        assertEquals(1,check(c,1).get("created").asInt());
        var list=data(c.send("GET","/notifications",null,null,false),200).get("items");
        assertEquals("REVIEW_REMINDER",list.at("/0/kind").asText());
        assertTrue(list.toString().contains("/account/teams/"+f.source().team()+"/reviews/"+f.b().user+"/eligibility"));
        due(c);assertEquals(0,check(c,1).get("created").asInt());
        var other=submitted();
        save(other.f().b(),0,false,true);
        assertEquals(0,check(other.f().b(),1).get("created").asInt());
    }
}
