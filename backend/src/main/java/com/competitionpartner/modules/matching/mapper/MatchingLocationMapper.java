package com.competitionpartner.modules.matching.mapper;
import com.competitionpartner.modules.user.dto.PersonalLocationDtos.Mode;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface MatchingLocationMapper {
    @Select("SELECT city_id FROM team_submission_position_location_cities WHERE submission_id=#{submission} AND position_id=#{position} ORDER BY city_id")
    List<Long> required(@Param("submission") long submission,@Param("position") long position);
    @Select("SELECT use_for_matching FROM user_location_preferences WHERE user_id=#{actor}") Boolean permitted(long actor);
    @Select("SELECT mode FROM user_location_preferences WHERE user_id=#{actor} AND use_for_matching=TRUE") Mode authorizedMode(long actor);
    @Select("SELECT c.city_id FROM user_location_cities c JOIN user_location_preferences p ON p.user_id=c.user_id WHERE c.user_id=#{actor} AND p.use_for_matching=TRUE ORDER BY c.city_id") List<Long> authorizedCities(long actor);
}
