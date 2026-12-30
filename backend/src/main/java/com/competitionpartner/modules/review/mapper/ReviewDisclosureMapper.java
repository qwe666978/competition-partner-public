package com.competitionpartner.modules.review.mapper;

import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ReviewDisclosureMapper {
    record Disclosure(String policyVersion,Instant firstDisplayedAt) {}
    @Select("SELECT policy_version,first_displayed_at FROM review_score_disclosures WHERE team_id=#{team} AND reviewer_id=#{author} AND reviewee_id=#{recipient}")
    Disclosure read(@Param("team") long team,@Param("author") long author,@Param("recipient") long recipient);
    @Insert("INSERT INTO review_score_disclosures(team_id,reviewer_id,reviewee_id,policy_version,first_displayed_at) VALUES(#{team},#{author},#{recipient},'REVIEW_APPEAL_WINDOW_V1',#{first}) ON DUPLICATE KEY UPDATE first_displayed_at=first_displayed_at")
    void record(@Param("team") long team,@Param("author") long author,@Param("recipient") long recipient,@Param("first") Instant first);
}
