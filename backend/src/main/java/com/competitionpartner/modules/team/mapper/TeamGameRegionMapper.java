package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.dto.TeamGameRegionDtos.Region;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamGameRegionMapper {
    @Select("SELECT region_id FROM team_game_region_drafts WHERE team_id=#{team}") Long selected(long team);
    @Select("SELECT CAST(r.id AS CHAR) id,CAST(d.platform_id AS CHAR) platform_id,r.code,r.name,(r.enabled AND p.enabled AND g.enabled) enabled FROM team_game_region_drafts d JOIN matching_game_regions r ON r.id=d.region_id AND r.platform_id=d.platform_id JOIN matching_game_platforms p ON p.id=d.platform_id JOIN matching_games g ON g.id=p.game_id WHERE d.team_id=#{team}") Region draft(long team);
    @Delete("DELETE FROM team_game_region_drafts WHERE team_id=#{team}") void clear(long team);
    @Insert("INSERT INTO team_game_region_drafts(team_id,platform_id,region_id) VALUES(#{team},#{platform},#{region})") void put(@Param("team") long team,@Param("platform") long platform,@Param("region") long region);
    @Insert("INSERT INTO team_submission_game_regions(submission_id,team_id,platform_id,region_id,code,name) SELECT #{submission},d.team_id,d.platform_id,r.id,r.code,r.name FROM team_game_region_drafts d JOIN matching_game_regions r ON r.id=d.region_id AND r.platform_id=d.platform_id WHERE d.team_id=#{team}") void copy(@Param("submission") long submission,@Param("team") long team);
    @Select("SELECT CAST(region_id AS CHAR) id,CAST(platform_id AS CHAR) platform_id,code,name,TRUE enabled FROM team_submission_game_regions WHERE submission_id=#{submission}") Region submitted(long submission);
}
