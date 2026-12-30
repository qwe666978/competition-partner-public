package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.dto.PositionSportDtos.*;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PositionSportMapper {
    record PositionRow(long id,String code,String title,boolean draftEnabled,Instant retiredAt) {}
    record RuleRow(long sportId,Mode mode,boolean hardRequired) {}
    @Select("SELECT id,code,title,draft_enabled,retired_at FROM team_positions WHERE team_id=#{team} AND code=#{code}")
    PositionRow position(@Param("team") long team,@Param("code") String code);
    @Select("SELECT id,code,title,draft_enabled,retired_at FROM team_positions WHERE team_id=#{team} AND retired_at IS NULL AND draft_enabled=TRUE ORDER BY id") List<PositionRow> active(long team);
    @Select("SELECT sport_id,mode,hard_required FROM team_position_sport_rules WHERE position_id=#{position}") RuleRow rule(long position);
    @Select("SELECT sport_position_id FROM team_position_sport_choices WHERE position_id=#{position} ORDER BY sport_position_id") List<Long> ids(long position);
    @Select("SELECT id FROM matching_sport_positions WHERE sport_id=#{sport} AND id=#{id} AND enabled=TRUE FOR SHARE")
    Long lockEnabled(@Param("sport") long sport,@Param("id") long id);
    @Select("SELECT CAST(id AS CHAR) AS id,code,name,enabled FROM matching_sport_positions WHERE sport_id=#{sport} AND id=#{id}")
    SportPosition item(@Param("sport") long sport,@Param("id") long id);
    @Select("SELECT COUNT(*) FROM team_position_sport_rules r JOIN team_positions p ON p.id=r.position_id WHERE p.team_id=#{team} AND p.retired_at IS NULL") int declared(long team);
    @Delete("DELETE FROM team_position_sport_rules WHERE position_id=#{position}") void clear(long position);
    @Insert("INSERT INTO team_position_sport_rules VALUES(#{position},#{team},#{sport},#{mode},#{hard})")
    void put(@Param("position") long position,@Param("team") long team,@Param("sport") long sport,@Param("mode") Mode mode,@Param("hard") boolean hard);
    @Insert("INSERT INTO team_position_sport_choices VALUES(#{position},#{sport},#{id},#{slot})")
    void choice(@Param("position") long position,@Param("sport") long sport,@Param("id") long id,@Param("slot") int slot);
    @Insert("INSERT INTO team_submission_position_sport_rules SELECT p.submission_id,p.position_id,r.sport_id,r.mode,r.hard_required FROM team_submission_positions p JOIN team_position_sport_rules r ON r.position_id=p.position_id WHERE p.submission_id=#{submission}") void copyRules(long submission);
    @Insert("INSERT INTO team_submission_position_sport_choices SELECT p.submission_id,p.position_id,c.sport_id,c.sport_position_id,c.slot,s.code,s.name FROM team_submission_positions p JOIN team_position_sport_choices c ON c.position_id=p.position_id JOIN matching_sport_positions s ON s.id=c.sport_position_id WHERE p.submission_id=#{submission}") void copyChoices(long submission);
    @Select("SELECT sport_id,mode,hard_required FROM team_submission_position_sport_rules WHERE submission_id=#{submission} AND position_id=#{position}")
    RuleRow submittedRule(@Param("submission") long submission,@Param("position") long position);
    @Select("SELECT CAST(sport_position_id AS CHAR) AS id,code,name,TRUE AS enabled FROM team_submission_position_sport_choices WHERE submission_id=#{submission} AND position_id=#{position} ORDER BY sport_position_id")
    List<SportPosition> submittedItems(@Param("submission") long submission,@Param("position") long position);
    @Select("SELECT position_id FROM team_submission_position_sport_rules WHERE submission_id=#{submission} ORDER BY position_id") List<Long> submittedPositions(long submission);
}
