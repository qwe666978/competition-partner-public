package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.dto.PositionSportLevelDtos.Mode;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PositionSportLevelMapper {
    record Row(long sportId,Mode mode,boolean hardRequired,Long scaleId,Integer minimumIndex,Integer maximumIndex,Integer targetIndex) {}
    record Names(String scaleCode,String scaleName,String minimumCode,String minimumName,String maximumCode,String maximumName,String targetCode,String targetName) {}
    @Select("SELECT sport_id,mode,hard_required,scale_id,minimum_index,maximum_index,target_index FROM team_position_sport_level_rules WHERE position_id=#{position}")
    Row rule(long position);
    @Select("SELECT COUNT(*) FROM team_position_sport_level_rules r JOIN team_positions p ON p.id=r.position_id WHERE p.team_id=#{team} AND p.retired_at IS NULL") int declared(long team);
    @Delete("DELETE FROM team_position_sport_level_rules WHERE position_id=#{position}") void clear(long position);
    @Insert("INSERT INTO team_position_sport_level_rules VALUES(#{position},#{team},#{row.sportId},#{row.mode},#{row.hardRequired},#{row.scaleId},#{row.minimumIndex},#{row.maximumIndex},#{row.targetIndex})")
    void put(@Param("position") long position,@Param("team") long team,@Param("row") Row row);
    @Select("SELECT id FROM matching_sport_level_scales WHERE sport_id=#{sport} AND id=#{scale} AND enabled=TRUE FOR SHARE")
    Long lockEnabled(@Param("sport") long sport,@Param("scale") long scale);
    @Insert("""
        INSERT INTO team_submission_position_sport_levels
        SELECT p.submission_id,p.position_id,r.sport_id,r.mode,r.hard_required,r.scale_id,s.code,s.name,
            r.minimum_index,lo.code,lo.name,r.maximum_index,hi.code,hi.name,r.target_index,target.code,target.name
        FROM team_submission_positions p JOIN team_position_sport_level_rules r ON r.position_id=p.position_id
        LEFT JOIN matching_sport_level_scales s ON s.id=r.scale_id
        LEFT JOIN matching_sport_scale_levels lo ON lo.scale_id=r.scale_id AND lo.level_index=r.minimum_index
        LEFT JOIN matching_sport_scale_levels hi ON hi.scale_id=r.scale_id AND hi.level_index=r.maximum_index
        LEFT JOIN matching_sport_scale_levels target ON target.scale_id=r.scale_id AND target.level_index=r.target_index
        WHERE p.submission_id=#{submission}
        """) void copy(long submission);
    @Select("SELECT sport_id,mode,hard_required,scale_id,minimum_index,maximum_index,target_index FROM team_submission_position_sport_levels WHERE submission_id=#{submission} AND position_id=#{position}")
    Row submitted(@Param("submission") long submission,@Param("position") long position);
    @Select("SELECT scale_code,scale_name,minimum_code,minimum_name,maximum_code,maximum_name,target_code,target_name FROM team_submission_position_sport_levels WHERE submission_id=#{submission} AND position_id=#{position}")
    Names names(@Param("submission") long submission,@Param("position") long position);
    @Select("SELECT position_id FROM team_submission_position_sport_levels WHERE submission_id=#{submission} ORDER BY position_id") List<Long> positions(long submission);
}
