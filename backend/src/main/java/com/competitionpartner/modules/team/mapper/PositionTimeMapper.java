package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.dto.PositionTimeDtos.*;
import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PositionTimeMapper {
    record PositionRow(long positionId,String code,String title,SyncMode syncMode,BigDecimal weeklyHours,Boolean hardMinimum) {}
    @Select("SELECT p.id AS position_id,p.code,p.title,COALESCE(r.sync_mode,'UNKNOWN') AS sync_mode,r.weekly_hours,COALESCE(r.hard_minimum,FALSE) AS hard_minimum FROM team_positions p LEFT JOIN team_position_time_drafts r ON r.position_id=p.id WHERE p.team_id=#{team} AND p.retired_at IS NULL AND p.draft_enabled=TRUE ORDER BY p.code")
    List<PositionRow> positions(long team);
    @Delete("DELETE FROM team_position_time_drafts WHERE position_id=#{position}") void clear(long position);
    @Insert("INSERT INTO team_position_time_drafts(position_id,sync_mode,weekly_hours,hard_minimum) VALUES(#{position},#{r.syncMode},#{r.weeklyHours},#{r.hardMinimum})")
    void put(@Param("position") long position,@Param("r") Rule rule);
    @Insert("INSERT INTO team_submission_position_time_rules(submission_id,position_id,sync_mode,weekly_hours,hard_minimum) SELECT p.submission_id,p.position_id,r.sync_mode,r.weekly_hours,r.hard_minimum FROM team_submission_positions p JOIN team_position_time_drafts r ON r.position_id=p.position_id WHERE p.submission_id=#{submission}")
    void copy(long submission);
    @Select("SELECT sync_mode,weekly_hours,hard_minimum FROM team_submission_position_time_rules WHERE submission_id=#{submission} AND position_id=#{position}")
    Rule submitted(@Param("submission") long submission,@Param("position") long position);
}
