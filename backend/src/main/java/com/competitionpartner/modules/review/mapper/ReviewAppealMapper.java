package com.competitionpartner.modules.review.mapper;
import com.competitionpartner.modules.review.dto.ReviewAppealDtos.View;
import com.competitionpartner.modules.competition.domain.IdempotencyRow;
import java.time.Instant;
import org.apache.ibatis.annotations.*;
@Mapper
public interface ReviewAppealMapper {
    @Select("SELECT id,state,policy_version,submitted_at,reason FROM review_appeals WHERE team_id=#{team} AND reviewer_id=#{author} AND reviewee_id=#{actor}")
    View read(@Param("team") long team,@Param("author") long author,@Param("actor") long actor);
    @Select("SELECT COUNT(*) FROM review_appeals WHERE team_id=#{team} AND reviewer_id=#{author} AND reviewee_id=#{actor}")
    int exists(@Param("team") long team,@Param("author") long author,@Param("actor") long actor);
    @Insert("INSERT INTO review_appeals(team_id,reviewer_id,reviewee_id,id,policy_version,state,reason,submitted_at) VALUES(#{team},#{author},#{actor},#{id},'REVIEW_APPEAL_SUBMIT_V1','SUBMITTED',#{reason},#{now})")
    void insert(@Param("team") long team,@Param("author") long author,@Param("actor") long actor,@Param("id") String id,@Param("reason") String reason,@Param("now") Instant now);
    @Select("SELECT request_hash,response_json FROM business_idempotency WHERE actor_user_id=#{actor} AND operation='REVIEW_APPEAL_SUBMIT' AND target_id=#{team} AND idempotency_key=#{key}")
    IdempotencyRow replay(@Param("actor") long actor,@Param("team") long team,@Param("key") String key);
    @Insert("INSERT INTO business_idempotency(actor_user_id,operation,target_id,idempotency_key,request_hash,response_json) VALUES(#{actor},'REVIEW_APPEAL_SUBMIT',#{team},#{key},#{hash},#{response})")
    void remember(@Param("actor") long actor,@Param("team") long team,@Param("key") String key,@Param("hash") String hash,@Param("response") String response);
}
