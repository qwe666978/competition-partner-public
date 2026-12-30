package com.competitionpartner.modules.review.mapper;

import com.competitionpartner.modules.review.domain.CooperationWindow;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CooperationWindowMapper {
    @Select("SELECT request_hash,response_json FROM business_idempotency WHERE actor_user_id=#{actor} AND operation='REVIEW_WINDOW_PREPARE' AND target_id=#{team} AND idempotency_key=#{key}")
    com.competitionpartner.modules.competition.domain.IdempotencyRow replay(@Param("actor") long actor,@Param("team") long team,@Param("key") String key);
    @Insert("INSERT INTO business_idempotency(actor_user_id,operation,target_id,idempotency_key,request_hash,response_json) VALUES(#{actor},'REVIEW_WINDOW_PREPARE',#{team},#{key},#{hash},#{response})")
    void remember(@Param("actor") long actor,@Param("team") long team,@Param("key") String key,@Param("hash") String hash,@Param("response") String response);
    record Team(long id,long scopeId,long revisionId,Instant endedAt) {}
    record Member(long id,long userId,Instant joinedAt,Instant leftAt) {}
    @Select("SELECT scope_id FROM teams WHERE id=#{id}") Long scope(long id);
    @Select("SELECT id,scope_id,COALESCE(working_revision_id,creation_revision_id) AS revision_id,ended_at FROM teams WHERE id=#{id} FOR UPDATE") Team lockTeam(long id);
    @Select("SELECT id,scope_id,COALESCE(working_revision_id,creation_revision_id) AS revision_id,ended_at FROM teams WHERE id=#{id}") Team readTeam(long id);
    @Select("SELECT id,user_id,joined_at,left_at FROM team_memberships WHERE team_id=#{team} AND user_id=#{user} ORDER BY id")
    List<Member> history(@Param("team") long team,@Param("user") long user);
    @Select("SELECT * FROM review_cooperation_windows WHERE team_id=#{team} AND user_low_id=#{low} AND user_high_id=#{high}")
    CooperationWindow read(@Param("team") long team,@Param("low") long low,@Param("high") long high);
    @Insert("INSERT INTO review_cooperation_windows(team_id,scope_id,user_low_id,user_high_id,low_membership_id,high_membership_id,source_revision_id,source_ends_at,team_ended_at,policy_version,overlap_micros,threshold_reached_at,termination_at,opens_at,closes_at,prepared_by,prepared_at) VALUES(#{teamId},#{scopeId},#{userLowId},#{userHighId},#{lowMembershipId},#{highMembershipId},#{sourceRevisionId},#{sourceEndsAt},#{teamEndedAt},#{policyVersion},#{overlapMicros},#{thresholdReachedAt},#{terminationAt},#{opensAt},#{closesAt},#{preparedBy},#{preparedAt})")
    void insert(CooperationWindow window);
}
