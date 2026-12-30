package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.Mode;
import com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.Position;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PersonalSportPositionMapper {
    record Row(long version, Mode mode) {}
    record Selection(long id, boolean enabled) {}
    String CONTEXTS="""
        (SELECT sport_id FROM user_sport_position_preferences WHERE user_id=#{user}
         UNION SELECT c.sport_id FROM user_sport_choices c JOIN user_sport_preferences p ON p.user_id=c.user_id
           WHERE c.user_id=#{user} AND p.mode='SELECTED')
        """;
    @Select("SELECT sport_id FROM "+CONTEXTS+" known_sports ORDER BY sport_id LIMIT 20 OFFSET #{offset}")
    List<Long> contexts(@Param("user") long user, @Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM "+CONTEXTS+" known_sports")
    long contextCount(long user);

    @Select("SELECT version,mode FROM user_sport_position_preferences WHERE user_id=#{user} AND sport_id=#{sport}")
    Row find(@Param("user") long user, @Param("sport") long sport);

    @Select("""
        SELECT EXISTS(SELECT 1 FROM user_sport_preferences p JOIN user_sport_choices c ON c.user_id=p.user_id
          WHERE p.user_id=#{user} AND p.mode='SELECTED' AND c.sport_id=#{sport})
        """)
    boolean sportSelected(@Param("user") long user, @Param("sport") long sport);

    @Select("""
        SELECT CAST(p.id AS CHAR) AS id,p.code,p.name,p.enabled
        FROM user_sport_position_choices c JOIN matching_sport_positions p ON p.id=c.position_id AND p.sport_id=c.sport_id
        WHERE c.user_id=#{user} AND c.sport_id=#{sport} ORDER BY p.id
        """)
    List<Position> choices(@Param("user") long user, @Param("sport") long sport);

    /** Matching needs only stable identities and current availability, never private choice labels. */
    @Select("""
        SELECT p.id,p.enabled FROM user_sport_position_choices c
        JOIN matching_sport_positions p ON p.id=c.position_id AND p.sport_id=c.sport_id
        WHERE c.user_id=#{user} AND c.sport_id=#{sport} ORDER BY p.id
        """)
    List<Selection> matchingChoices(@Param("user") long user,@Param("sport") long sport);

    @Select("SELECT id,enabled FROM matching_sport_positions WHERE sport_id=#{sport} AND id=#{position} FOR SHARE")
    Selection selectionLock(@Param("sport") long sport, @Param("position") long position);

    @Insert("""
        INSERT INTO user_sport_position_preferences(user_id,sport_id,version,mode,updated_at)
        VALUES(#{user},#{sport},1,#{mode},#{now})
        """)
    void insert(@Param("user") long user, @Param("sport") long sport, @Param("mode") Mode mode, @Param("now") Instant now);

    @Update("""
        UPDATE user_sport_position_preferences SET version=version+1,mode=#{mode},updated_at=#{now}
        WHERE user_id=#{user} AND sport_id=#{sport} AND version=#{version}
        """)
    int update(@Param("user") long user, @Param("sport") long sport, @Param("version") long version,
               @Param("mode") Mode mode, @Param("now") Instant now);

    @Delete("DELETE FROM user_sport_position_choices WHERE user_id=#{user} AND sport_id=#{sport}")
    void clear(@Param("user") long user, @Param("sport") long sport);

    @Insert("INSERT INTO user_sport_position_choices(user_id,sport_id,position_id) VALUES(#{user},#{sport},#{position})")
    void add(@Param("user") long user, @Param("sport") long sport, @Param("position") long position);
}
