package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.dto.TeamSportVenueDtos.*;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamSportVenueMapper {
    @Select("SELECT city_id FROM team_sport_venue_drafts WHERE team_id=#{team}") Long city(long team);
    @Select("""
        SELECT CAST(v.id AS CHAR) AS id,v.code,v.name,v.enabled FROM team_sport_venue_choices c
        JOIN matching_sport_venues v ON v.id=c.venue_id AND v.city_id=c.city_id
        WHERE c.team_id=#{team} ORDER BY v.id
        """) List<Venue> venues(long team);
    @Select("SELECT CAST(id AS CHAR) AS id,code,name,enabled FROM matching_sport_venues WHERE city_id=#{city} AND id=#{venue} FOR SHARE")
    Venue selectionLock(@Param("city") long city,@Param("venue") long venue);
    @Delete("DELETE FROM team_sport_venue_drafts WHERE team_id=#{team}") void clear(long team);
    @Insert("INSERT INTO team_sport_venue_drafts(team_id,city_id) VALUES(#{team},#{city})")
    void put(@Param("team") long team,@Param("city") long city);
    @Insert("INSERT INTO team_sport_venue_choices(team_id,city_id,venue_id,slot) VALUES(#{team},#{city},#{venue},#{slot})")
    void choice(@Param("team") long team,@Param("city") long city,@Param("venue") long venue,@Param("slot") int slot);
    @Insert("""
        INSERT INTO team_submission_sport_venues(submission_id,team_id,city_id,region_name,city_name)
        SELECT #{submission},d.team_id,d.city_id,c.region_name,c.city_name
        FROM team_sport_venue_drafts d JOIN matching_cities c ON c.id=d.city_id WHERE d.team_id=#{team}
        """) void copyCity(@Param("submission") long submission,@Param("team") long team);
    @Insert("""
        INSERT INTO team_submission_sport_venue_choices(submission_id,city_id,venue_id,slot,code,name)
        SELECT #{submission},c.city_id,c.venue_id,c.slot,v.code,v.name
        FROM team_sport_venue_choices c JOIN matching_sport_venues v ON v.id=c.venue_id AND v.city_id=c.city_id
        WHERE c.team_id=#{team}
        """) void copyVenues(@Param("submission") long submission,@Param("team") long team);
    @Select("SELECT CAST(city_id AS CHAR) AS id,region_name,city_name,TRUE AS enabled FROM team_submission_sport_venues WHERE submission_id=#{submission}")
    City submittedCity(long submission);
    @Select("SELECT CAST(venue_id AS CHAR) AS id,code,name,TRUE AS enabled FROM team_submission_sport_venue_choices WHERE submission_id=#{submission} ORDER BY venue_id")
    List<Venue> submittedVenues(long submission);
}
