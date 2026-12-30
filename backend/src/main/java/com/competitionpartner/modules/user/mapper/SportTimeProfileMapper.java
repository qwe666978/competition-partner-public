package com.competitionpartner.modules.user.mapper;
import java.util.List;
import org.apache.ibatis.annotations.*;
/** Minimum time-only projection; no goals, skills, preferences or teammate records. */
@Mapper
public interface SportTimeProfileMapper {
    record Slot(int weekday,int startMinute,int endMinute,String validFrom,String validTo) {}
    @Select("SELECT time_zone FROM user_match_preferences WHERE user_id=#{user}") String zone(long user);
    @Select("SELECT weekday,start_minute,end_minute,CAST(valid_from AS CHAR) AS valid_from,CAST(valid_to AS CHAR) AS valid_to FROM user_availability WHERE user_id=#{user} ORDER BY weekday,start_minute,valid_from,id")
    List<Slot> slots(long user);
}
