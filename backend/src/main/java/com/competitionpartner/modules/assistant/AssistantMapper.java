package com.competitionpartner.modules.assistant;

import java.time.*;
import java.math.BigDecimal;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AssistantMapper {
    record Request(String operationKey,long userId,String fingerprint,LocalDate budgetDay,long chargeMicros,
                   String state,String model,BigDecimal inputRate,BigDecimal outputRate,Long inputTokens,Long outputTokens,
                   Instant createdAt,Instant expiresAt,Instant settledAt) {}
    @Select("SELECT id FROM assistant_budget_control WHERE id=1 FOR UPDATE") int lock();
    @Select("SELECT * FROM assistant_requests WHERE operation_key=#{key}") Request find(String key);
    @Select("SELECT COALESCE(SUM(charge_micros),0) FROM assistant_requests WHERE budget_day=#{day}") long used(LocalDate day);
    @Select("SELECT COUNT(*) FROM assistant_requests WHERE state='PENDING' AND expires_at>#{now}") int active(Instant now);
    @Select("SELECT COUNT(*) FROM assistant_requests WHERE state='PENDING' AND expires_at>#{now} AND user_id=#{user}") int activeUser(@Param("user") long user,@Param("now") Instant now);
    @Select("SELECT COUNT(*) FROM assistant_requests WHERE user_id=#{user} AND created_at>=#{since}") int recent(@Param("user") long user,@Param("since") Instant since);
    @Update("UPDATE assistant_requests SET state='UNKNOWN',settled_at=#{now} WHERE state='PENDING' AND expires_at<=#{now}") int expire(Instant now);
    @Insert("""
        INSERT INTO assistant_requests(operation_key,user_id,fingerprint,budget_day,charge_micros,state,model,input_rate,output_rate,created_at,expires_at)
        VALUES(#{operationKey},#{userId},#{fingerprint},#{budgetDay},#{chargeMicros},'PENDING',#{model},#{inputRate},#{outputRate},#{createdAt},#{expiresAt})
        """) void insert(Request row);
    @Update("""
        UPDATE assistant_requests SET state=#{state},charge_micros=#{charge},input_tokens=#{input},output_tokens=#{output},settled_at=#{now}
        WHERE operation_key=#{key} AND state='PENDING'
        """) int settle(@Param("key") String key,@Param("state") String state,@Param("charge") long charge,
                         @Param("input") Long input,@Param("output") Long output,@Param("now") Instant now);
}
