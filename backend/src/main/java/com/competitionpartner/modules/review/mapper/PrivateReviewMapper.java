package com.competitionpartner.modules.review.mapper;

import com.competitionpartner.modules.review.domain.StoredReview;
import com.competitionpartner.modules.competition.domain.IdempotencyRow;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PrivateReviewMapper {
    @Insert("INSERT INTO collaboration_reviews(team_id,reviewer_id,reviewee_id,user_low_id,user_high_id,policy_version,submitted_at,explanation) VALUES(#{review.teamId},#{review.reviewerId},#{review.revieweeId},#{review.userLowId},#{review.userHighId},#{review.policyVersion},#{review.submittedAt},#{explanation})")
    void insert(@Param("review") StoredReview review,@Param("explanation") String explanation);
    @Select("SELECT explanation FROM collaboration_reviews WHERE team_id=#{team} AND reviewer_id=#{actor} AND reviewee_id=#{target}")
    String explanation(@Param("team") long team,@Param("actor") long actor,@Param("target") long target);
    @Select("SELECT request_hash,response_json FROM business_idempotency WHERE actor_user_id=#{actor} AND operation='PRIVATE_REVIEW_SUBMIT' AND target_id=#{team} AND idempotency_key=#{key}")
    IdempotencyRow replay(@Param("actor") long actor,@Param("team") long team,@Param("key") String key);
    @Insert("INSERT INTO business_idempotency(actor_user_id,operation,target_id,idempotency_key,request_hash,response_json) VALUES(#{actor},'PRIVATE_REVIEW_SUBMIT',#{team},#{key},#{hash},#{response})")
    void remember(@Param("actor") long actor,@Param("team") long team,@Param("key") String key,@Param("hash") String hash,@Param("response") String response);
}
