package com.competitionpartner.modules.auth.mapper;

import com.competitionpartner.modules.auth.dto.AccountChanges.*;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AccountChangeMapper {
    String FIELDS="request_id,CAST(user_id AS CHAR) user_id,change_type,state,created_at,handled_at,explanation";
    @Select("SELECT "+FIELDS+" FROM account_change_requests WHERE user_id=#{user} ORDER BY created_at DESC,request_id LIMIT 30")
    List<Request> mine(long user);
    @Select("SELECT "+FIELDS+" FROM account_change_requests WHERE user_id<>#{admin} AND state='PENDING' "+
            "AND (#{userId} IS NULL OR user_id=#{userId}) ORDER BY created_at,request_id LIMIT 50")
    List<Request> inbox(long admin, Long userId);
    @Select("SELECT "+FIELDS+" FROM account_change_requests WHERE request_id=#{request}")
    Request find(String request);
    @Select("SELECT security_version FROM account_change_requests WHERE request_id=#{request} AND state='PENDING' FOR UPDATE")
    Long lockPending(String request);
    @Select("SELECT EXISTS(SELECT 1 FROM teams WHERE captain_id=#{user} AND lifecycle='ACTIVE')")
    boolean hasTeam(long user);
    @Insert("""
        INSERT INTO account_change_requests(request_id,user_id,change_type,security_version,created_at)
        VALUES(#{id},#{user},#{type},#{version},#{now})
        """)
    void create(String id,long user,Type type,long version,Instant now);
    @Update("""
        UPDATE account_change_requests SET handler_id=#{actor},state=#{state},explanation=#{explanation},handled_at=#{now}
        WHERE request_id=#{request} AND state='PENDING'
        """)
    int finish(String request,long actor,String state,String explanation,Instant now);
    @Update("""
        UPDATE users SET status=#{next},security_version=security_version+1
        WHERE id=#{user} AND status=#{before} AND security_version=#{version}
        """)
    int status(long user,long version,String before,String next);
    @Insert("""
        INSERT INTO account_status_actions(user_id,actor_id,previous_status,new_status,reason,request_id,created_at)
        VALUES(#{user},#{actor},#{before},#{next},#{reason},#{request},#{now})
        """)
    void audit(long user,long actor,String before,String next,String reason,String request,Instant now);
    @Select("""
        SELECT CAST(user_id AS CHAR),CAST(actor_id AS CHAR),previous_status,new_status,reason,request_id,created_at
        FROM account_status_actions
        WHERE (#{userId} IS NULL OR user_id=#{userId})
        ORDER BY id DESC LIMIT 50
        """)
    List<StatusAction> actions(@Param("userId") Long userId);

    @Select("""
        SELECT EXISTS(SELECT 1 FROM account_status_actions a
          WHERE a.id=(SELECT MAX(id) FROM account_status_actions WHERE user_id=#{user})
            AND a.new_status='DISABLED' AND a.request_id=#{request})
        """)
    boolean lastDeactivation(long user,String request);
}
