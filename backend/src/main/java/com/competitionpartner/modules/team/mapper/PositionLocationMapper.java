package com.competitionpartner.modules.team.mapper;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.*;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PositionLocationMapper {
    record PositionRow(long positionId,String code,String title) {}
    @Select("SELECT id AS position_id,code,title FROM team_positions WHERE team_id=#{team} AND retired_at IS NULL AND draft_enabled=TRUE ORDER BY code") List<PositionRow> positions(long team);
    @Select("SELECT mode FROM team_position_location_drafts WHERE position_id=#{position}") Mode mode(long position);
    @Select("SELECT city_id FROM team_position_location_cities WHERE position_id=#{position} ORDER BY city_id") List<Long> cities(long position);
    @Delete("DELETE FROM team_position_location_drafts WHERE position_id=#{position}") void clear(long position);
    @Insert("INSERT INTO team_position_location_drafts VALUES(#{position},#{mode})") void put(@Param("position") long position,@Param("mode") Mode mode);
    @Insert("INSERT INTO team_position_location_cities VALUES(#{position},#{city},#{slot})") void city(@Param("position") long position,@Param("city") long city,@Param("slot") int slot);
    @Insert("INSERT INTO team_submission_position_location_rules SELECT p.submission_id,p.position_id,r.mode FROM team_submission_positions p JOIN team_position_location_drafts r ON r.position_id=p.position_id WHERE p.submission_id=#{submission}") void copyRules(long submission);
    @Select("SELECT position_id FROM team_submission_position_location_rules WHERE submission_id=#{submission} ORDER BY position_id") List<Long> submittedPositions(long submission);
    @Insert("INSERT INTO team_submission_position_location_cities VALUES(#{submission},#{position},#{city.id},#{slot},#{city.regionName},#{city.cityName})") void frozenCity(@Param("submission") long submission,@Param("position") long position,@Param("city") City city,@Param("slot") int slot);
    @Select("SELECT mode FROM team_submission_position_location_rules WHERE submission_id=#{submission} AND position_id=#{position}") Mode submittedMode(@Param("submission") long submission,@Param("position") long position);
    @Select("SELECT CAST(city_id AS CHAR) AS id,region_name,city_name FROM team_submission_position_location_cities WHERE submission_id=#{submission} AND position_id=#{position} ORDER BY city_id") List<City> submittedCities(@Param("submission") long submission,@Param("position") long position);
}
