package com.competitionpartner.modules.team.mapper;
import org.apache.ibatis.annotations.*;
import com.competitionpartner.modules.team.dto.TeamSportDtos.Sport;
@Mapper public interface TeamSportMapper {
 @Select("SELECT s.id FROM team_sport_drafts d JOIN matching_sports s ON s.id=d.sport_id WHERE d.team_id=#{team}") Long selected(long team);
 @Select("SELECT CAST(s.id AS CHAR) AS id,s.code,s.name,s.enabled FROM team_sport_drafts d JOIN matching_sports s ON s.id=d.sport_id WHERE d.team_id=#{team}") Sport draft(long team);
 @Delete("DELETE FROM team_sport_drafts WHERE team_id=#{team}") void clear(long team);
 @Insert("INSERT INTO team_sport_drafts(team_id,sport_id) VALUES(#{team},#{sport})") void put(@Param("team") long team,@Param("sport") long sport);
 @Insert("INSERT INTO team_submission_sports(submission_id,team_id,sport_id,code,name) SELECT #{submission},d.team_id,s.id,s.code,s.name FROM team_sport_drafts d JOIN matching_sports s ON s.id=d.sport_id WHERE d.team_id=#{team}") void copy(@Param("submission") long submission,@Param("team") long team);
 @Select("SELECT CAST(sport_id AS CHAR) AS id,code,name,TRUE AS enabled FROM team_submission_sports WHERE submission_id=#{submission}") Sport submitted(long submission);
}
