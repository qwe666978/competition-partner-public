package com.competitionpartner.modules.review.mapper;

import com.competitionpartner.modules.review.domain.StoredReview;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** Storage primitives, not an authorized submission service. Callers must own a transaction. */
@Mapper
public interface ReviewStorageMapper {
    record Score(String dimension,int score) {}
    @Select("SELECT COUNT(*) FROM collaboration_reviews WHERE team_id=#{team} AND reviewer_id=#{reviewer} AND reviewee_id=#{reviewee}")
    int exists(@Param("team") long team,@Param("reviewer") long reviewer,@Param("reviewee") long reviewee);
    @Select("SELECT team_id,reviewer_id,reviewee_id,user_low_id,user_high_id,policy_version,submitted_at FROM collaboration_reviews WHERE team_id=#{team} AND reviewer_id=#{reviewer} AND reviewee_id=#{reviewee}")
    StoredReview read(@Param("team") long team,@Param("reviewer") long reviewer,@Param("reviewee") long reviewee);
    @Select("SELECT dimension,score FROM review_scores WHERE team_id=#{team} AND reviewer_id=#{reviewer} AND reviewee_id=#{reviewee} ORDER BY dimension")
    List<Score> scores(@Param("team") long team,@Param("reviewer") long reviewer,@Param("reviewee") long reviewee);
    @Insert("INSERT INTO collaboration_reviews(team_id,reviewer_id,reviewee_id,user_low_id,user_high_id,policy_version,submitted_at) VALUES(#{teamId},#{reviewerId},#{revieweeId},#{userLowId},#{userHighId},#{policyVersion},#{submittedAt})")
    void insert(StoredReview review);
    @Insert("INSERT INTO review_scores(team_id,reviewer_id,reviewee_id,dimension,score) VALUES(#{team},#{reviewer},#{reviewee},#{dimension},#{score})")
    void insertScore(@Param("team") long team,@Param("reviewer") long reviewer,@Param("reviewee") long reviewee,@Param("dimension") String dimension,@Param("score") int score);
}
