package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.Mode;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PersonalSportLevelMapper {
    record Row(long version, Mode mode, Long scaleId, Integer levelIndex) {}
    record Selection(long id, boolean enabled, int levelCount) {}
    String CONTEXTS = """
        (SELECT sport_id FROM user_sport_level_preferences WHERE user_id=#{user}
         UNION SELECT c.sport_id FROM user_sport_choices c JOIN user_sport_preferences p ON p.user_id=c.user_id
           WHERE c.user_id=#{user} AND p.mode='SELECTED')
        """;
    @Select("SELECT sport_id FROM " + CONTEXTS + " known_sports ORDER BY sport_id LIMIT 20 OFFSET #{offset}")
    List<Long> contexts(@Param("user") long user, @Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM " + CONTEXTS + " known_sports")
    long contextCount(long user);
    @Select("SELECT version,mode,scale_id,level_index FROM user_sport_level_preferences WHERE user_id=#{user} AND sport_id=#{sport}")
    Row find(@Param("user") long user, @Param("sport") long sport);
    @Select("""
        SELECT id,enabled,level_count FROM matching_sport_level_scales
        WHERE sport_id=#{sport} AND id=#{scale} FOR SHARE
        """)
    Selection selectionLock(@Param("sport") long sport, @Param("scale") long scale);
    @Insert("""
        INSERT INTO user_sport_level_preferences(user_id,sport_id,version,mode,scale_id,level_index,updated_at)
        VALUES(#{user},#{sport},1,#{mode},#{scale},#{index},#{now})
        """)
    int insert(@Param("user") long user, @Param("sport") long sport, @Param("mode") Mode mode,
               @Param("scale") Long scale, @Param("index") Integer index, @Param("now") Instant now);
    @Update("""
        UPDATE user_sport_level_preferences SET version=version+1,mode=#{mode},scale_id=#{scale},level_index=#{index},updated_at=#{now}
        WHERE user_id=#{user} AND sport_id=#{sport} AND version=#{version}
        """)
    int update(@Param("user") long user, @Param("sport") long sport, @Param("version") long version,
               @Param("mode") Mode mode, @Param("scale") Long scale, @Param("index") Integer index,
               @Param("now") Instant now);
}
