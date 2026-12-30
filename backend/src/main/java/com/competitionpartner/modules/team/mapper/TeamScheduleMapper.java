package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.dto.TeamScheduleDtos.Slot;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamScheduleMapper {
    @Select("SELECT time_zone FROM team_schedule_drafts WHERE team_id=#{team}") String draftZone(long team);
    @Select("SELECT weekday,start_minute,end_minute,CAST(valid_from AS CHAR) AS valid_from,CAST(valid_to AS CHAR) AS valid_to FROM team_schedule_draft_slots WHERE team_id=#{team} ORDER BY slot_number") List<Slot> draftSlots(long team);
    @Insert("INSERT INTO team_schedule_drafts(team_id,time_zone) VALUES(#{team},#{zone}) ON DUPLICATE KEY UPDATE time_zone=#{zone}") void zone(@Param("team") long team,@Param("zone") String zone);
    @Delete("DELETE FROM team_schedule_draft_slots WHERE team_id=#{team}") void clear(long team);
    @Insert("INSERT INTO team_schedule_draft_slots(team_id,slot_number,weekday,start_minute,end_minute,valid_from,valid_to) VALUES(#{team},#{number},#{s.weekday},#{s.startMinute},#{s.endMinute},#{s.validFrom},#{s.validTo})")
    void slot(@Param("team") long team,@Param("number") int number,@Param("s") Slot slot);
    @Insert("INSERT INTO team_submission_schedules(submission_id,team_id,time_zone) SELECT #{submission},team_id,time_zone FROM team_schedule_drafts WHERE team_id=#{team}") void copyZone(@Param("submission") long submission,@Param("team") long team);
    @Insert("INSERT INTO team_submission_schedule_slots(submission_id,slot_number,weekday,start_minute,end_minute,valid_from,valid_to) SELECT #{submission},slot_number,weekday,start_minute,end_minute,valid_from,valid_to FROM team_schedule_draft_slots WHERE team_id=#{team}") void copySlots(@Param("submission") long submission,@Param("team") long team);
    @Select("SELECT time_zone FROM team_submission_schedules WHERE submission_id=#{submission}") String submittedZone(long submission);
    @Select("SELECT weekday,start_minute,end_minute,CAST(valid_from AS CHAR) AS valid_from,CAST(valid_to AS CHAR) AS valid_to FROM team_submission_schedule_slots WHERE submission_id=#{submission} ORDER BY slot_number") List<Slot> submittedSlots(long submission);
}
