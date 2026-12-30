package com.competitionpartner.modules.team.mapper;
import com.competitionpartner.modules.team.dto.PositionExperienceDtos.*;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface PositionExperienceMapper {
 record PositionRow(long positionId,String code,String title,Mode mode,Integer expectedCount){public Rule experienceRequirement(){return new Rule(mode,expectedCount);}}
 @Select("SELECT p.id AS position_id,p.code,p.title,COALESCE(r.mode,'UNKNOWN') AS mode,r.expected_count FROM team_positions p LEFT JOIN team_position_experience_drafts r ON r.position_id=p.id WHERE p.team_id=#{team} AND p.draft_enabled=TRUE AND p.retired_at IS NULL ORDER BY p.code") List<PositionRow> positions(long team);
 @Delete("DELETE FROM team_position_experience_drafts WHERE position_id=#{position}") void clear(long position);
 @Insert("INSERT INTO team_position_experience_drafts(position_id,mode,expected_count) VALUES(#{position},#{rule.mode},#{rule.expectedCount})") void put(@Param("position") long position,@Param("rule") Rule rule);
 @Insert("INSERT INTO team_submission_position_experience_rules(submission_id,position_id,mode,expected_count) SELECT p.submission_id,p.position_id,r.mode,r.expected_count FROM team_submission_positions p JOIN team_position_experience_drafts r ON r.position_id=p.position_id WHERE p.submission_id=#{submission}") void copy(long submission);
 @Select("SELECT mode,expected_count FROM team_submission_position_experience_rules WHERE submission_id=#{submission} AND position_id=#{position}") Rule submitted(@Param("submission") long submission,@Param("position") long position);
}
