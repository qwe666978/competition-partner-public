package com.competitionpartner.modules.matching.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface GamePlatformMapper {
    @Select("SELECT id,game_id,code,name,enabled,version FROM matching_game_platforms WHERE game_id=#{game} AND id=#{id}")
    Row find(@Param("game") long game, @Param("id") long id);
    @Select("SELECT id,game_id,code,name,enabled,version FROM matching_game_platforms WHERE game_id=#{game} AND id=#{id} FOR SHARE")
    Row selectionLock(@Param("game") long game, @Param("id") long id);
    class Row {
        public Long id;
        public long gameId;
        public String code;
        public String name;
        public boolean enabled;
        public long version;
    }

    @Select("""
        SELECT id,game_id,code,name,enabled,version FROM matching_game_platforms
        WHERE game_id=#{game} AND (#{all} OR enabled=TRUE)
          AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0)
        ORDER BY code,name,id LIMIT #{size} OFFSET #{offset}
        """)
    List<Row> list(@Param("game") long game, @Param("all") boolean all,
                   @Param("keyword") String keyword, @Param("size") int size,
                   @Param("offset") long offset);

    @Select("""
        SELECT COUNT(*) FROM matching_game_platforms
        WHERE game_id=#{game} AND (#{all} OR enabled=TRUE)
          AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0)
        """)
    long count(@Param("game") long game, @Param("all") boolean all,
               @Param("keyword") String keyword);

    @Select("""
        SELECT id,game_id,code,name,enabled,version FROM matching_game_platforms
        WHERE game_id=#{game} AND id=#{id} FOR UPDATE
        """)
    Row lock(@Param("game") long game, @Param("id") long id);

    @Insert("""
        INSERT INTO matching_game_platforms(game_id,code,name,enabled,version,created_at,updated_at)
        VALUES(#{row.gameId},#{row.code},#{row.name},FALSE,1,#{now},#{now})
        """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    void insert(@Param("row") Row row, @Param("now") Instant now);

    @Update("""
        UPDATE matching_game_platforms SET name=#{name},version=version+1,updated_at=#{now}
        WHERE game_id=#{game} AND id=#{id} AND version=#{version}
        """)
    int rename(@Param("game") long game, @Param("id") long id,
               @Param("version") long version, @Param("name") String name,
               @Param("now") Instant now);

    @Update("""
        UPDATE matching_game_platforms SET enabled=#{enabled},version=version+1,updated_at=#{now}
        WHERE game_id=#{game} AND id=#{id} AND version=#{version}
        """)
    int state(@Param("game") long game, @Param("id") long id,
              @Param("version") long version, @Param("enabled") boolean enabled,
              @Param("now") Instant now);

    @Insert("""
        INSERT INTO matching_game_platform_events
            (platform_id,game_id,version,actor_id,action,name_snapshot,reason,created_at)
        VALUES(#{row.id},#{row.gameId},#{row.version},#{actor},#{action},#{row.name},#{reason},#{now})
        """)
    int event(@Param("row") Row row, @Param("actor") long actor,
              @Param("action") String action, @Param("reason") String reason,
              @Param("now") Instant now);
}
