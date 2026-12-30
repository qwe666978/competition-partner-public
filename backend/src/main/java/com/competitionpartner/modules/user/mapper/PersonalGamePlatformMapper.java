package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.dto.PersonalGamePlatformDtos.Mode;
import com.competitionpartner.modules.user.dto.PersonalGamePlatformDtos.Platform;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PersonalGamePlatformMapper {
    record Row(long version, Mode mode) {}
    String CONTEXTS="""
        (SELECT game_id FROM user_game_platform_preferences WHERE user_id=#{user}
         UNION SELECT c.game_id FROM user_game_choices c JOIN user_game_preferences p ON p.user_id=c.user_id
           WHERE c.user_id=#{user} AND p.mode='SELECTED')
        """;
    @Select("SELECT game_id FROM "+CONTEXTS+" known_games ORDER BY game_id LIMIT 20 OFFSET #{offset}")
    List<Long> contexts(@Param("user") long user, @Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM "+CONTEXTS+" known_games")
    long contextCount(long user);

    @Select("SELECT version,mode FROM user_game_platform_preferences WHERE user_id=#{user} AND game_id=#{game}")
    Row find(@Param("user") long user, @Param("game") long game);

    @Select("""
        SELECT EXISTS(SELECT 1 FROM user_game_preferences p JOIN user_game_choices c ON c.user_id=p.user_id
          WHERE p.user_id=#{user} AND p.mode='SELECTED' AND c.game_id=#{game})
        """)
    boolean gameSelected(@Param("user") long user, @Param("game") long game);

    @Select("""
        SELECT CAST(p.id AS CHAR) AS id,p.code,p.name,p.enabled
        FROM user_game_platform_choices c JOIN matching_game_platforms p ON p.id=c.platform_id AND p.game_id=c.game_id
        WHERE c.user_id=#{user} AND c.game_id=#{game} ORDER BY p.id
        """)
    List<Platform> choices(@Param("user") long user, @Param("game") long game);

    @Insert("""
        INSERT INTO user_game_platform_preferences(user_id,game_id,version,mode,updated_at)
        VALUES(#{user},#{game},1,#{mode},#{now})
        """)
    void insert(@Param("user") long user, @Param("game") long game, @Param("mode") Mode mode, @Param("now") Instant now);

    @Update("""
        UPDATE user_game_platform_preferences SET version=version+1,mode=#{mode},updated_at=#{now}
        WHERE user_id=#{user} AND game_id=#{game} AND version=#{version}
        """)
    int update(@Param("user") long user, @Param("game") long game, @Param("version") long version,
               @Param("mode") Mode mode, @Param("now") Instant now);

    @Delete("DELETE FROM user_game_platform_choices WHERE user_id=#{user} AND game_id=#{game}")
    void clear(@Param("user") long user, @Param("game") long game);

    @Insert("INSERT INTO user_game_platform_choices(user_id,game_id,platform_id) VALUES(#{user},#{game},#{platform})")
    void add(@Param("user") long user, @Param("game") long game, @Param("platform") long platform);
}
