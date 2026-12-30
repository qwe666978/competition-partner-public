package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.dto.MatchingProfileUpdate;
import com.competitionpartner.modules.user.dto.MatchingProfileUpdate.AvailabilitySlot;
import com.competitionpartner.modules.user.dto.MatchingProfileResponse.SelfReportedSkill;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MatchingProfileMapper {
    record Root(long version,String timeZone,String cooperationMode) {}
    @Select("SELECT version,time_zone,cooperation_mode FROM user_match_preferences WHERE user_id=#{userId}")
    Root root(long userId);
    @Select("SELECT code FROM user_preference_tags WHERE user_id=#{userId} AND kind=#{kind} ORDER BY code")
    List<String> tags(@Param("userId") long userId,@Param("kind") String kind);
    @Select("""
        SELECT CAST(s.id AS CHAR) AS skill_id,s.domain,s.code,s.name,us.level,'SELF_REPORTED' AS source
        FROM user_skills us JOIN skills s ON s.id=us.skill_id WHERE us.user_id=#{userId} ORDER BY s.id
        """)
    List<SelfReportedSkill> skills(long userId);
    @Select("""
        SELECT weekday,start_minute,end_minute,valid_from,valid_to FROM user_availability
        WHERE user_id=#{userId} ORDER BY weekday,start_minute,valid_from,id
        """)
    List<AvailabilitySlot> availability(long userId);
    @Update("""
        UPDATE user_match_preferences SET time_zone=#{p.timeZone},cooperation_mode=#{p.cooperationMode},version=version+1
        WHERE user_id=#{userId} AND version=#{p.expectedVersion}
        """)
    int updateRoot(@Param("userId") long userId,@Param("p") MatchingProfileUpdate update);
    @Delete("DELETE FROM user_skills WHERE user_id=#{userId}") void clearSkills(long userId);
    @Delete("DELETE FROM user_availability WHERE user_id=#{userId}") void clearAvailability(long userId);
    @Delete("DELETE FROM user_preference_tags WHERE user_id=#{userId}") void clearTags(long userId);
    @Insert("INSERT INTO user_skills(user_id,skill_id,level) VALUES(#{userId},#{skillId},#{level})")
    void insertSkill(@Param("userId") long userId,@Param("skillId") long skillId,@Param("level") int level);
    @Insert("INSERT INTO user_preference_tags(user_id,kind,code) VALUES(#{userId},#{kind},#{code})")
    void insertTag(@Param("userId") long userId,@Param("kind") String kind,@Param("code") String code);
    @Insert("""
        INSERT INTO user_availability(user_id,weekday,start_minute,end_minute,valid_from,valid_to)
        VALUES(#{userId},#{slot.weekday},#{slot.startMinute},#{slot.endMinute},#{slot.validFrom},#{slot.validTo})
        """)
    void insertAvailability(@Param("userId") long userId,@Param("slot") AvailabilitySlot slot);
}
