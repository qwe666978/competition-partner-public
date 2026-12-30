package com.competitionpartner.modules.user.mapper;
import org.apache.ibatis.annotations.*;
import java.time.Instant;
import java.util.List;
import com.competitionpartner.modules.user.dto.PersonalGameDtos.Mode;
import com.competitionpartner.modules.user.dto.PersonalGameDtos.Game;
@Mapper
public interface PersonalGameMapper {
 record Row(long version,Mode mode) {}
 @Select("SELECT version,mode FROM user_game_preferences WHERE user_id=#{user}") Row find(long user);
 @Select("SELECT CAST(s.id AS CHAR) AS id,s.code,s.name,s.enabled FROM user_game_choices c JOIN matching_games s ON s.id=c.game_id WHERE c.user_id=#{user} ORDER BY s.id") List<Game> choices(long user);
 @Insert("INSERT INTO user_game_preferences(user_id,version,mode,updated_at) VALUES(#{user},1,#{mode},#{now})") void insert(@Param("user") long user,@Param("mode") Mode mode,@Param("now") Instant now);
 @Update("UPDATE user_game_preferences SET version=version+1,mode=#{mode},updated_at=#{now} WHERE user_id=#{user} AND version=#{version}") int update(@Param("user") long user,@Param("version") long version,@Param("mode") Mode mode,@Param("now") Instant now);
 @Delete("DELETE FROM user_game_choices WHERE user_id=#{user}") void clear(long user);
 @Insert("INSERT INTO user_game_choices(user_id,game_id) VALUES(#{user},#{game})") void add(@Param("user") long user,@Param("game") long game);
}
