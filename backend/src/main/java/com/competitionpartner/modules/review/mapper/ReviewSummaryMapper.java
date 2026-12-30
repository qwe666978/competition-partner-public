package com.competitionpartner.modules.review.mapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ReviewSummaryMapper {
    record Grant(boolean enabled,long version,long source,long eligibilityVersion) {}
    record Dimension(String dimension,BigDecimal average,long reviewers,long teams,long samples) {}
    @Select("""
        SELECT enabled,version,sharing_version source,eligibility_version FROM review_summary_grants
        WHERE team_id=#{team} AND reviewer_id=#{actor} AND reviewee_id=#{target}
        """)
    Grant author(long actor,long team,long target);

    @Insert("""
        INSERT INTO review_summary_grants(team_id,reviewer_id,reviewee_id,version,enabled,sharing_version,eligibility_version,updated_at)
        VALUES(#{team},#{actor},#{target},#{version},#{enabled},#{source},#{eligibility},#{now})
        ON DUPLICATE KEY UPDATE enabled=#{enabled},version=#{version},sharing_version=#{source},
            eligibility_version=#{eligibility},updated_at=#{now}
        """)
    void setAuthor(long actor,long team,long target,long version,boolean enabled,long source,long eligibility,Instant now);

    @Select("""
        SELECT enabled,version,profile_generation source,eligibility_version FROM review_summary_preferences
        WHERE owner_id=#{actor}
        """)
    Grant owner(long actor);
    @Insert("""
        INSERT INTO review_summary_preferences(owner_id,version,enabled,profile_generation,eligibility_version,updated_at)
        VALUES(#{actor},#{version},#{enabled},#{source},#{eligibility},#{now})
        ON DUPLICATE KEY UPDATE enabled=#{enabled},version=#{version},profile_generation=#{source},
            eligibility_version=#{eligibility},updated_at=#{now}
        """)
    void setOwner(long actor,long version,boolean enabled,long source,long eligibility,Instant now);

    // 一条 SQL 复用对方可见性条件，连同五维完整性在同一快照内核对。不读取私有说明。
    @Select("""
        SELECT s.dimension, ROUND(AVG(s.score),2) average,COUNT(DISTINCT r.reviewer_id) reviewers,
            COUNT(DISTINCT r.team_id) teams,COUNT(*) samples
        FROM review_summary_grants d
        JOIN collaboration_reviews r ON r.team_id=d.team_id AND r.reviewee_id=d.reviewee_id AND r.reviewer_id=d.reviewer_id
        JOIN review_score_sharing g ON g.team_id=r.team_id AND g.reviewer_id=r.reviewer_id AND g.reviewee_id=r.reviewee_id
        JOIN users u ON u.id=d.reviewer_id AND u.status='ACTIVE' AND u.age_band='ADULT'
        JOIN review_cooperation_windows w ON w.team_id=r.team_id AND w.user_low_id=r.user_low_id AND w.user_high_id=r.user_high_id
        JOIN review_scores s ON s.team_id=r.team_id AND s.reviewer_id=r.reviewer_id AND s.reviewee_id=r.reviewee_id
        WHERE d.reviewee_id=#{owner} AND d.enabled=1 AND u.resume_eligibility_version=d.eligibility_version
          AND g.allow_scores=1 AND g.version=d.sharing_version
          AND 5=(SELECT COUNT(*) FROM review_scores x WHERE x.team_id=r.team_id AND x.reviewer_id=r.reviewer_id AND x.reviewee_id=r.reviewee_id)
        """+ReviewSharingMapper.VISIBLE+"""
        GROUP BY s.dimension ORDER BY s.dimension
        """)
    List<Dimension> means(long owner,Instant now);
}
