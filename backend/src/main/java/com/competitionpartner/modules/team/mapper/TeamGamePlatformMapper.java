package com.competitionpartner.modules.team.mapper;

import org.apache.ibatis.annotations.*;
import com.competitionpartner.modules.team.dto.TeamGamePlatformDtos.Platform;

@Mapper
public interface TeamGamePlatformMapper {
    @Select("SELECT platform_id FROM team_game_platform_drafts WHERE team_id=#{team}") Long selected(long team);
    @Select("SELECT CAST(p.id AS CHAR) AS id,CAST(d.game_id AS CHAR) AS game_id,p.code,p.name,(p.enabled AND g.enabled) AS enabled FROM team_game_platform_drafts d JOIN matching_game_platforms p ON p.id=d.platform_id AND p.game_id=d.game_id JOIN matching_games g ON g.id=d.game_id WHERE d.team_id=#{team}") Platform draft(long team);
    @Delete("DELETE FROM team_game_platform_drafts WHERE team_id=#{team}") void clear(long team);
    @Insert("INSERT INTO team_game_platform_drafts(team_id,game_id,platform_id) VALUES(#{team},#{game},#{platform})") void put(@Param("team") long team,@Param("game") long game,@Param("platform") long platform);
    @Insert("INSERT INTO team_submission_game_platforms(submission_id,team_id,game_id,platform_id,code,name) SELECT #{submission},d.team_id,d.game_id,p.id,p.code,p.name FROM team_game_platform_drafts d JOIN matching_game_platforms p ON p.id=d.platform_id AND p.game_id=d.game_id WHERE d.team_id=#{team}") void copy(@Param("submission") long submission,@Param("team") long team);
    @Select("SELECT CAST(platform_id AS CHAR) AS id,CAST(game_id AS CHAR) AS game_id,code,name,TRUE AS enabled FROM team_submission_game_platforms WHERE submission_id=#{submission}") Platform submitted(long submission);
}
