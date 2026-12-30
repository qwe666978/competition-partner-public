package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.dto.PersonalSportVenueDtos.Mode;
import com.competitionpartner.modules.user.dto.PersonalSportVenueDtos.Venue;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PersonalSportVenueMapper {
    record Row(long version, Mode mode) {}
    record Selection(long id, boolean enabled) {}
    @Select("SELECT city_id FROM user_sport_venue_preferences WHERE user_id=#{user} ORDER BY city_id LIMIT 20 OFFSET #{offset}")
    List<Long> contexts(@Param("user") long user, @Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM user_sport_venue_preferences WHERE user_id=#{user}")
    long contextCount(long user);

    @Select("SELECT version,mode FROM user_sport_venue_preferences WHERE user_id=#{user} AND city_id=#{city}")
    Row find(@Param("user") long user, @Param("city") long city);

    @Select("""
        SELECT CAST(p.id AS CHAR) AS id,p.code,p.name,p.enabled
        FROM user_sport_venue_choices c JOIN matching_sport_venues p ON p.id=c.venue_id AND p.city_id=c.city_id
        WHERE c.user_id=#{user} AND c.city_id=#{city} ORDER BY p.id
        """)
    List<Venue> choices(@Param("user") long user, @Param("city") long city);

    @Select("SELECT id,enabled FROM matching_sport_venues WHERE city_id=#{city} AND id=#{venue} FOR SHARE")
    Selection selectionLock(@Param("city") long city, @Param("venue") long venue);

    @Insert("""
        INSERT INTO user_sport_venue_preferences(user_id,city_id,version,mode,updated_at)
        VALUES(#{user},#{city},1,#{mode},#{now})
        """)
    void insert(@Param("user") long user, @Param("city") long city, @Param("mode") Mode mode, @Param("now") Instant now);

    @Update("""
        UPDATE user_sport_venue_preferences SET version=version+1,mode=#{mode},updated_at=#{now}
        WHERE user_id=#{user} AND city_id=#{city} AND version=#{version}
        """)
    int update(@Param("user") long user, @Param("city") long city, @Param("version") long version,
               @Param("mode") Mode mode, @Param("now") Instant now);

    @Delete("DELETE FROM user_sport_venue_choices WHERE user_id=#{user} AND city_id=#{city}")
    void clear(@Param("user") long user, @Param("city") long city);

    @Insert("INSERT INTO user_sport_venue_choices(user_id,city_id,venue_id) VALUES(#{user},#{city},#{venue})")
    void add(@Param("user") long user, @Param("city") long city, @Param("venue") long venue);
}
