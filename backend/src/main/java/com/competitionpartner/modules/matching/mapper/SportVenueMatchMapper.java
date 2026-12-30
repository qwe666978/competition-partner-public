package com.competitionpartner.modules.matching.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;
import com.competitionpartner.modules.user.dto.PersonalSportVenueDtos.Mode;

/** Minimum facts only. Personal methods must follow the independent consent check. */
@Mapper
public interface SportVenueMatchMapper {
    record Venue(long id, boolean enabled) {}
    @Select("SELECT city_id FROM team_submission_sport_venues WHERE submission_id=#{submission}")
    Long teamCity(long submission);
    @Select("SELECT enabled FROM matching_cities WHERE id=#{city}") Boolean cityEnabled(long city);
    @Select("""
        SELECT v.id,v.enabled FROM team_submission_sport_venue_choices c
        JOIN matching_sport_venues v ON v.id=c.venue_id AND v.city_id=c.city_id
        WHERE c.submission_id=#{submission} AND c.city_id=#{city} ORDER BY v.id
        """)
    List<Venue> teamVenues(@Param("submission") long submission,@Param("city") long city);
    @Select("SELECT mode FROM user_sport_venue_preferences WHERE user_id=#{actor} AND city_id=#{city}")
    Mode personalMode(@Param("actor") long actor,@Param("city") long city);
    @Select("""
        SELECT v.id,v.enabled FROM user_sport_venue_choices c
        JOIN matching_sport_venues v ON v.id=c.venue_id AND v.city_id=c.city_id
        WHERE c.user_id=#{actor} AND c.city_id=#{city} ORDER BY v.id
        """)
    List<Venue> personalVenues(@Param("actor") long actor,@Param("city") long city);
}
