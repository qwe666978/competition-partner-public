package com.competitionpartner.modules.matching.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface SportVenueMapper {
    class Row {
        public Long id;
        public long cityId;
        public String code;
        public String name;
        public boolean enabled;
        public long version;
    }

    @Select("""
        SELECT id,city_id,code,name,enabled,version FROM matching_sport_venues
        WHERE city_id=#{city} AND (#{all} OR enabled=TRUE)
          AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0)
        ORDER BY code,name,id LIMIT #{size} OFFSET #{offset}
        """)
    List<Row> list(@Param("city") long city, @Param("all") boolean all,
                   @Param("keyword") String keyword, @Param("size") int size,
                   @Param("offset") long offset);

    @Select("""
        SELECT COUNT(*) FROM matching_sport_venues
        WHERE city_id=#{city} AND (#{all} OR enabled=TRUE)
          AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0)
        """)
    long count(@Param("city") long city, @Param("all") boolean all,
               @Param("keyword") String keyword);

    @Select("""
        SELECT id,city_id,code,name,enabled,version FROM matching_sport_venues
        WHERE city_id=#{city} AND id=#{id} FOR UPDATE
        """)
    Row lock(@Param("city") long city, @Param("id") long id);

    @Insert("""
        INSERT INTO matching_sport_venues(city_id,code,name,enabled,version,created_at,updated_at)
        VALUES(#{row.cityId},#{row.code},#{row.name},FALSE,1,#{now},#{now})
        """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    void insert(@Param("row") Row row, @Param("now") Instant now);

    @Update("""
        UPDATE matching_sport_venues SET name=#{name},version=version+1,updated_at=#{now}
        WHERE city_id=#{city} AND id=#{id} AND version=#{version}
        """)
    int rename(@Param("city") long city, @Param("id") long id,
               @Param("version") long version, @Param("name") String name,
               @Param("now") Instant now);

    @Update("""
        UPDATE matching_sport_venues SET enabled=#{enabled},version=version+1,updated_at=#{now}
        WHERE city_id=#{city} AND id=#{id} AND version=#{version}
        """)
    int state(@Param("city") long city, @Param("id") long id,
              @Param("version") long version, @Param("enabled") boolean enabled,
              @Param("now") Instant now);

    @Insert("""
        INSERT INTO matching_sport_venue_events
            (venue_id,city_id,version,actor_id,action,name_snapshot,reason,created_at)
        VALUES(#{row.id},#{row.cityId},#{row.version},#{actor},#{action},#{row.name},#{reason},#{now})
        """)
    int event(@Param("row") Row row, @Param("actor") long actor,
              @Param("action") String action, @Param("reason") String reason,
              @Param("now") Instant now);
}
