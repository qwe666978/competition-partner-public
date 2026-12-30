package com.competitionpartner.modules.team.mapper;

import org.apache.ibatis.annotations.*;

@Mapper
public interface RecruitmentRevisionMapper {
    @Select("SELECT approved_submission_id FROM teams WHERE id=#{team}") Long approved(long team);
    @Select("SELECT COUNT(*) FROM teams WHERE id=#{team} AND recruitment_edit_base_id IS NOT NULL") int hasBaseline(long team);
    @Select("SELECT COUNT(*) FROM teams t JOIN team_submission_positions p ON p.submission_id=t.recruitment_edit_base_id WHERE t.id=#{team} AND p.code=#{code}")
    int retainedCode(@Param("team") long team,@Param("code") String code);
    @Update("UPDATE teams SET recruitment_edit_base_id=approved_submission_id,version=version+1 WHERE id=#{team} AND version=#{version} AND lifecycle='ACTIVE' AND approved_submission_id IS NOT NULL AND (recruitment_edit_base_id IS NULL OR recruitment_edit_base_id<>approved_submission_id) AND NOT EXISTS(SELECT 1 FROM team_recruitment_submissions r WHERE r.team_id=#{team} AND r.state='PENDING')")
    int begin(@Param("team") long team,@Param("version") long version);
    @Update("UPDATE teams SET approved_submission_id=NULL,version=version+1 WHERE id=#{team} AND version=#{version} AND lifecycle='ACTIVE'")
    int pauseForReview(@Param("team") long team,@Param("version") long version);
}
