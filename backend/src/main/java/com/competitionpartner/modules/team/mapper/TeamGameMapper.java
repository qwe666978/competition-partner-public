package com.competitionpartner.modules.team.mapper;
import org.apache.ibatis.annotations.*;
import com.competitionpartner.modules.team.dto.TeamGameDtos.Game;
@Mapper public interface TeamGameMapper {
 @Select("SELECT s.id FROM team_game_drafts d JOIN matching_games s ON s.id=d.game_id WHERE d.team_id=#{team}") Long selected(long team);
 @Select("SELECT CAST(s.id AS CHAR) AS id,s.code,s.name,s.enabled FROM team_game_drafts d JOIN matching_games s ON s.id=d.game_id WHERE d.team_id=#{team}") Game draft(long team);
 @Delete("DELETE FROM team_game_drafts WHERE team_id=#{team}") void clear(long team);
 @Insert("INSERT INTO team_game_drafts(team_id,game_id) VALUES(#{team},#{game})") void put(@Param("team") long team,@Param("game") long game);
 @Insert("INSERT INTO team_submission_games(submission_id,team_id,game_id,code,name) SELECT #{submission},d.team_id,s.id,s.code,s.name FROM team_game_drafts d JOIN matching_games s ON s.id=d.game_id WHERE d.team_id=#{team}") void copy(@Param("submission") long submission,@Param("team") long team);
 @Select("SELECT CAST(game_id AS CHAR) AS id,code,name,TRUE AS enabled FROM team_submission_games WHERE submission_id=#{submission}") Game submitted(long submission);
}
