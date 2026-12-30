package com.competitionpartner.modules.review.mapper;

import com.competitionpartner.modules.review.dto.ReviewAppealAccessDtos.Task;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ReviewAppealAccessMapper {
    record CaseRow(String id,long teamId,long authorId,long ownerId,Instant submittedAt) {}
    record Setting(boolean allowReview,long version) {}
    record Assignment(long reviewerId,Instant claimedAt) {}
    record Command(String appealId,String requestHash,Instant claimedAt) {}
    @Select("SELECT id,team_id,reviewer_id AS author_id,reviewee_id AS owner_id,submitted_at FROM review_appeals WHERE id=#{id}")
    CaseRow find(String id);
    @Select("SELECT COUNT(*) FROM review_appeal_decisions WHERE appeal_id=#{id}") int closed(String id);
    @Select("SELECT id,team_id,reviewer_id AS author_id,reviewee_id AS owner_id,submitted_at FROM review_appeals WHERE team_id=#{team} AND reviewer_id=#{author} AND reviewee_id=#{owner}")
    CaseRow own(@Param("team") long team,@Param("author") long author,@Param("owner") long owner);
    @Select("SELECT allow_review,version FROM review_appeal_authorizations WHERE appeal_id=#{id}")
    Setting setting(String id);
    @Select("SELECT reviewer_id,claimed_at FROM review_appeal_assignments WHERE appeal_id=#{id}")
    Assignment assignment(String id);
    @Select("SELECT COUNT(*) FROM user_roles WHERE user_id=#{actor} AND role IN ('MODERATOR','ADMIN')")
    @Options(useCache=false,flushCache=Options.FlushCachePolicy.TRUE)
    int role(long actor);
    String WHERE = """
        FROM review_appeals a JOIN review_appeal_authorizations g ON g.appeal_id=a.id AND g.allow_review=1
        JOIN users u ON u.id=a.reviewee_id AND u.status='ACTIVE'
        LEFT JOIN review_appeal_assignments c ON c.appeal_id=a.id
        WHERE a.reviewer_id<>#{actor} AND a.reviewee_id<>#{actor}
          AND NOT EXISTS(SELECT 1 FROM review_appeal_decisions d WHERE d.appeal_id=a.id)
          AND ((#{mine}=TRUE AND c.reviewer_id=#{actor}) OR (#{mine}=FALSE AND c.appeal_id IS NULL))
        """;
    @Select("SELECT a.id,a.submitted_at,IF(c.appeal_id IS NULL,'UNCLAIMED','CLAIMED') AS state " + WHERE + " ORDER BY a.submitted_at,a.id LIMIT #{size} OFFSET #{offset}")
    List<Task> list(@Param("actor") long actor,@Param("mine") boolean mine,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) " + WHERE)
    long count(@Param("actor") long actor,@Param("mine") boolean mine);
    @Insert("INSERT INTO review_appeal_authorizations(appeal_id,policy_version,allow_review,version,updated_at) VALUES(#{id},'REVIEW_APPEAL_ACCESS_V1',#{allowed},#{version},#{now}) ON DUPLICATE KEY UPDATE allow_review=#{allowed},version=#{version},updated_at=#{now}")
    void save(@Param("id") String id,@Param("allowed") boolean allowed,@Param("version") long version,@Param("now") Instant now);
    @Insert("INSERT INTO review_appeal_assignments(appeal_id,reviewer_id,claimed_at) VALUES(#{id},#{actor},#{now})")
    void claim(@Param("id") String id,@Param("actor") long actor,@Param("now") Instant now);
    @Select("SELECT appeal_id,request_hash,claimed_at FROM review_appeal_claim_commands WHERE actor_id=#{actor} AND request_key=#{key}")
    Command replay(@Param("actor") long actor,@Param("key") String key);
    @Insert("INSERT INTO review_appeal_claim_commands(actor_id,request_key,appeal_id,request_hash,claimed_at) VALUES(#{actor},#{key},#{id},#{hash},#{now})")
    void remember(@Param("actor") long actor,@Param("key") String key,@Param("id") String id,@Param("hash") String hash,@Param("now") Instant now);
    @Select("SELECT reason FROM review_appeals WHERE id=#{id}")
    String reason(String id);
    @Insert("INSERT INTO review_appeal_access_audit(appeal_id,actor_id,action,recorded_at) VALUES(#{id},#{actor},#{action},#{now})")
    void audit(@Param("id") String id,@Param("actor") long actor,@Param("action") String action,@Param("now") Instant now);
    @Select("SELECT request_hash,response_json FROM business_idempotency WHERE actor_user_id=#{actor} AND operation='REVIEW_APPEAL_AUTH' AND target_id=#{team} AND idempotency_key=#{key}")
    com.competitionpartner.modules.competition.domain.IdempotencyRow ownReplay(@Param("actor") long actor,@Param("team") long team,@Param("key") String key);
    @Insert("INSERT INTO business_idempotency(actor_user_id,operation,target_id,idempotency_key,request_hash,response_json) VALUES(#{actor},'REVIEW_APPEAL_AUTH',#{team},#{key},#{hash},#{response})")
    void ownRemember(@Param("actor") long actor,@Param("team") long team,@Param("key") String key,@Param("hash") String hash,@Param("response") String response);
}
