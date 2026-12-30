package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.dto.PositionCooperationDtos.Mode;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PositionCooperationMapper {
    record PositionRow(long positionId,String code,String title,Mode cooperationRequirement) {}
    @Select("SELECT p.id AS position_id,p.code,p.title,COALESCE(r.mode,'UNKNOWN') AS cooperation_requirement FROM team_positions p LEFT JOIN team_position_cooperation_drafts r ON r.position_id=p.id WHERE p.team_id=#{team} AND p.retired_at IS NULL AND p.draft_enabled=TRUE ORDER BY p.code")
    List<PositionRow> positions(long team);
    @Delete("DELETE FROM team_position_cooperation_drafts WHERE position_id=#{position}") void clear(long position);
    @Insert("INSERT INTO team_position_cooperation_drafts(position_id,mode) VALUES(#{position},#{mode})")
    void put(@Param("position") long position,@Param("mode") Mode mode);
    @Insert("INSERT INTO team_submission_position_cooperation_rules(submission_id,position_id,mode) SELECT p.submission_id,p.position_id,r.mode FROM team_submission_positions p JOIN team_position_cooperation_drafts r ON r.position_id=p.position_id WHERE p.submission_id=#{submission}")
    void copy(long submission);
    @Select("SELECT mode FROM team_submission_position_cooperation_rules WHERE submission_id=#{submission} AND position_id=#{position}")
    Mode submitted(@Param("submission") long submission,@Param("position") long position);
}
