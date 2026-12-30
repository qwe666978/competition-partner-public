package com.competitionpartner.modules.matching.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface GameRegionMapper {
    class Row {
        public Long id;
        public long platformId;
        public String code;
        public String name;
        public boolean enabled;
        public long version;
    }

    @Select("""
        SELECT id,platform_id,code,name,enabled,version FROM matching_game_regions
        WHERE platform_id=#{platform} AND (#{all} OR enabled=TRUE)
          AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0)
        ORDER BY code,name,id LIMIT #{size} OFFSET #{offset}
        """)
    List<Row> list(@Param("platform") long platform, @Param("all") boolean all,
                   @Param("keyword") String keyword, @Param("size") int size,
                   @Param("offset") long offset);

    @Select("""
        SELECT COUNT(*) FROM matching_game_regions
        WHERE platform_id=#{platform} AND (#{all} OR enabled=TRUE)
          AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0)
        """)
    long count(@Param("platform") long platform, @Param("all") boolean all,
               @Param("keyword") String keyword);

    @Select("""
        SELECT id,platform_id,code,name,enabled,version FROM matching_game_regions
        WHERE platform_id=#{platform} AND id=#{id} FOR UPDATE
        """)
    Row lock(@Param("platform") long platform, @Param("id") long id);

    @Select("SELECT id,platform_id,code,name,enabled,version FROM matching_game_regions WHERE platform_id=#{platform} AND id=#{id} FOR SHARE")
    Row selectionLock(@Param("platform") long platform,@Param("id") long id);

    @Insert("""
        INSERT INTO matching_game_regions(platform_id,code,name,enabled,version,created_at,updated_at)
        VALUES(#{row.platformId},#{row.code},#{row.name},FALSE,1,#{now},#{now})
        """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    void insert(@Param("row") Row row, @Param("now") Instant now);

    @Update("""
        UPDATE matching_game_regions SET name=#{name},version=version+1,updated_at=#{now}
        WHERE platform_id=#{platform} AND id=#{id} AND version=#{version}
        """)
    int rename(@Param("platform") long platform, @Param("id") long id,
               @Param("version") long version, @Param("name") String name,
               @Param("now") Instant now);

    @Update("""
        UPDATE matching_game_regions SET enabled=#{enabled},version=version+1,updated_at=#{now}
        WHERE platform_id=#{platform} AND id=#{id} AND version=#{version}
        """)
    int state(@Param("platform") long platform, @Param("id") long id,
              @Param("version") long version, @Param("enabled") boolean enabled,
              @Param("now") Instant now);

    @Insert("""
        INSERT INTO matching_game_region_events
            (region_id,platform_id,version,actor_id,action,name_snapshot,reason,created_at)
        VALUES(#{row.id},#{row.platformId},#{row.version},#{actor},#{action},#{row.name},#{reason},#{now})
        """)
    int event(@Param("row") Row row, @Param("actor") long actor,
              @Param("action") String action, @Param("reason") String reason,
              @Param("now") Instant now);
}
