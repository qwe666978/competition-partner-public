package com.competitionpartner.modules.user.mapper;
import org.apache.ibatis.annotations.*;
import java.time.Instant;
import java.util.List;
import com.competitionpartner.modules.user.dto.PersonalSportDtos.Mode;
import com.competitionpartner.modules.user.dto.PersonalSportDtos.Sport;
@Mapper
public interface PersonalSportMapper {
 record Row(long version,Mode mode) {}
 @Select("SELECT version,mode FROM user_sport_preferences WHERE user_id=#{user}") Row find(long user);
 @Select("SELECT CAST(s.id AS CHAR) AS id,s.code,s.name,s.enabled FROM user_sport_choices c JOIN matching_sports s ON s.id=c.sport_id WHERE c.user_id=#{user} ORDER BY s.id") List<Sport> choices(long user);
 @Insert("INSERT INTO user_sport_preferences(user_id,version,mode,updated_at) VALUES(#{user},1,#{mode},#{now})") void insert(@Param("user") long user,@Param("mode") Mode mode,@Param("now") Instant now);
 @Update("UPDATE user_sport_preferences SET version=version+1,mode=#{mode},updated_at=#{now} WHERE user_id=#{user} AND version=#{version}") int update(@Param("user") long user,@Param("version") long version,@Param("mode") Mode mode,@Param("now") Instant now);
 @Delete("DELETE FROM user_sport_choices WHERE user_id=#{user}") void clear(long user);
 @Insert("INSERT INTO user_sport_choices(user_id,sport_id) VALUES(#{user},#{sport})") void add(@Param("user") long user,@Param("sport") long sport);
}
