package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.dto.PersonalLocationDtos.Mode;
import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PersonalLocationMapper {
    record Stored(long version,Mode mode,boolean useForMatching,boolean displaySummary) {}
    @Select("SELECT version,mode,use_for_matching,display_summary FROM user_location_preferences WHERE user_id=#{actor}")
    Stored read(long actor);
    @Insert("INSERT INTO user_location_preferences(user_id,version,mode,use_for_matching,display_summary,updated_at) VALUES(#{actor},#{s.version},#{s.mode},#{s.useForMatching},#{s.displaySummary},#{now})")
    void insert(@Param("actor") long actor,@Param("s") Stored stored,@Param("now") Instant now);
    @Update("UPDATE user_location_preferences SET version=#{s.version},mode=#{s.mode},use_for_matching=#{s.useForMatching},display_summary=#{s.displaySummary},updated_at=#{now} WHERE user_id=#{actor} AND version=#{expected}")
    int update(@Param("actor") long actor,@Param("expected") long expected,@Param("s") Stored stored,@Param("now") Instant now);
    @Select("SELECT city_id FROM user_location_cities WHERE user_id=#{actor} ORDER BY city_id") java.util.List<Long> cities(long actor);
    @Delete("DELETE FROM user_location_cities WHERE user_id=#{actor}") void clearCities(long actor);
    @Insert("INSERT INTO user_location_cities VALUES(#{actor},#{city},#{slot})") void city(@Param("actor") long actor,@Param("city") long city,@Param("slot") int slot);
    // Keep only the grant choices and whether content changed; do not copy private mode history.
    @Insert("INSERT INTO user_location_preference_events(user_id,version,content_changed,use_for_matching,display_summary,created_at) VALUES(#{actor},#{s.version},#{changed},#{s.useForMatching},#{s.displaySummary},#{now})")
    void event(@Param("actor") long actor,@Param("s") Stored stored,@Param("changed") boolean changed,@Param("now") Instant now);
}
