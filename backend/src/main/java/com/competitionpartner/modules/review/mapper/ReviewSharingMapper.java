package com.competitionpartner.modules.review.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ReviewSharingMapper {
    record Setting(boolean allowScores,long version) {}
    record Command(String requestHash,boolean allowScores,long resultVersion) {}
    @Select("SELECT allow_scores,version FROM review_score_sharing WHERE team_id=#{team} AND reviewer_id=#{actor} AND reviewee_id=#{target}")
    Setting read(@Param("team") long team,@Param("actor") long actor,@Param("target") long target);
    @Select("SELECT request_hash,allow_scores,result_version FROM review_score_sharing_commands WHERE team_id=#{team} AND reviewer_id=#{actor} AND request_key=#{key}")
    Command replay(@Param("team") long team,@Param("actor") long actor,@Param("key") String key);
    @Insert("INSERT INTO review_score_sharing(team_id,reviewer_id,reviewee_id,allow_scores,version,policy_version,recorded_at) VALUES(#{team},#{actor},#{target},#{allowed},#{version},'RECIPIENT_SCORES_V1',#{now}) ON DUPLICATE KEY UPDATE allow_scores=#{allowed},version=#{version},recorded_at=#{now}")
    void save(@Param("team") long team,@Param("actor") long actor,@Param("target") long target,@Param("allowed") boolean allowed,@Param("version") long version,@Param("now") Instant now);
    @Insert("INSERT INTO review_score_sharing_commands(team_id,reviewer_id,reviewee_id,request_key,request_hash,allow_scores,result_version,confirmed,policy_version,recorded_at) VALUES(#{team},#{actor},#{target},#{key},#{hash},#{allowed},#{version},TRUE,'RECIPIENT_SCORES_V1',#{now})")
    void remember(@Param("team") long team,@Param("actor") long actor,@Param("target") long target,@Param("key") String key,@Param("hash") String hash,@Param("allowed") boolean allowed,@Param("version") long version,@Param("now") Instant now);
    // 双向提交或到期才能显示。复核记录单独保留，未结案仍以初次决定为准。
    String VISIBLE="""
          AND NOT EXISTS(SELECT 1 FROM review_appeals a JOIN review_appeal_decisions d ON d.appeal_id=a.id
             LEFT JOIN review_reconsiderations rc ON rc.appeal_id=a.id
             WHERE a.team_id=r.team_id AND a.reviewer_id=r.reviewer_id AND a.reviewee_id=r.reviewee_id AND COALESCE(rc.outcome,d.outcome)='HIDE_RECEIVED')
          AND (#{now}>=w.closes_at OR EXISTS(SELECT 1 FROM collaboration_reviews reverse_review
               WHERE reverse_review.team_id=r.team_id AND reverse_review.reviewer_id=r.reviewee_id AND reverse_review.reviewee_id=r.reviewer_id))
        """;
    // One statement observes sharing, both directions, time and all scores in the same snapshot.
    // No hidden-state reason, text, author identity or timestamps are selected.
    @Select("""
        SELECT s.dimension,s.score FROM collaboration_reviews r
        JOIN review_score_sharing g ON g.team_id=r.team_id AND g.reviewer_id=r.reviewer_id AND g.reviewee_id=r.reviewee_id AND g.allow_scores=1
        JOIN review_cooperation_windows w ON w.team_id=r.team_id AND w.user_low_id=r.user_low_id AND w.user_high_id=r.user_high_id
        JOIN users a ON a.id=r.reviewer_id AND a.status='ACTIVE'
        JOIN users b ON b.id=r.reviewee_id AND b.status='ACTIVE'
        JOIN review_scores s ON s.team_id=r.team_id AND s.reviewer_id=r.reviewer_id AND s.reviewee_id=r.reviewee_id
        WHERE r.team_id=#{team} AND r.reviewer_id=#{author} AND r.reviewee_id=#{actor}
        """+VISIBLE+"""
        ORDER BY s.dimension
        """)
    List<ReviewStorageMapper.Score> received(@Param("team") long team,@Param("actor") long actor,@Param("author") long author,@Param("now") Instant now);
}
