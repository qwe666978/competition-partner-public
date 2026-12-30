package com.competitionpartner.modules.matching.mapper;

import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.Level;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface SportLevelScaleMapper {
    class Row {
        public Long id;
        public long sportId;
        public String code;
        public String name;
        public int levelCount;
        public boolean enabled;
        public long version;
    }

    @Select("""
        SELECT id,sport_id,code,name,level_count,enabled,version FROM matching_sport_level_scales
        WHERE sport_id=#{sport}
          AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0)
        ORDER BY code,id LIMIT #{size} OFFSET #{offset}
        """)
    List<Row> list(@Param("sport") long sport, @Param("keyword") String keyword,
                   @Param("size") int size, @Param("offset") long offset);

    @Select("""
        SELECT COUNT(*) FROM matching_sport_level_scales WHERE sport_id=#{sport}
          AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0)
        """)
    long count(@Param("sport") long sport, @Param("keyword") String keyword);

    @Select("SELECT id,sport_id,code,name,level_count,enabled,version FROM matching_sport_level_scales WHERE sport_id=#{sport} AND id=#{id}")
    Row find(@Param("sport") long sport, @Param("id") long id);

    @Select("SELECT id,sport_id,code,name,level_count,enabled,version FROM matching_sport_level_scales WHERE sport_id=#{sport} AND id=#{id} FOR UPDATE")
    Row lock(@Param("sport") long sport, @Param("id") long id);

    @Select("SELECT id FROM matching_sport_level_scales WHERE sport_id=#{sport} AND enabled=TRUE")
    Long active(long sport);

    @Select("SELECT level_index AS `index`,code,name FROM matching_sport_scale_levels WHERE scale_id=#{scale} ORDER BY level_index")
    List<Level> levels(long scale);

    @Insert("""
        INSERT INTO matching_sport_level_scales(sport_id,code,name,level_count,enabled,version,created_at,updated_at)
        VALUES(#{row.sportId},#{row.code},#{row.name},#{row.levelCount},FALSE,1,#{now},#{now})
        """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    void insert(@Param("row") Row row, @Param("now") Instant now);

    @Insert("INSERT INTO matching_sport_scale_levels(scale_id,level_index,code,name) VALUES(#{scale},#{index},#{code},#{name})")
    int level(@Param("scale") long scale, @Param("index") int index,
              @Param("code") String code, @Param("name") String name);

    @Update("""
        UPDATE matching_sport_level_scales SET enabled=#{enabled},version=version+1,updated_at=#{now}
        WHERE sport_id=#{sport} AND id=#{id} AND version=#{version}
        """)
    int state(@Param("sport") long sport, @Param("id") long id,
              @Param("version") long version, @Param("enabled") boolean enabled,
              @Param("now") Instant now);

    @Insert("""
        INSERT INTO matching_sport_level_scale_events(scale_id,sport_id,version,actor_id,action,reason,created_at)
        VALUES(#{row.id},#{row.sportId},#{row.version},#{actor},#{action},#{reason},#{now})
        """)
    int event(@Param("row") Row row, @Param("actor") long actor, @Param("action") String action,
              @Param("reason") String reason, @Param("now") Instant now);
}
