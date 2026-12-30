package com.competitionpartner.modules.matching.mapper;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface SportCatalogMapper {
    @Update("UPDATE matching_sports SET name=#{name},version=version+1,updated_at=#{now} WHERE id=#{id} AND version=#{version}")
    int rename(@Param("id") long id,@Param("version") long version,@Param("name") String name,@Param("now") Instant now);
    @Select("SELECT id,code,name,enabled,version FROM matching_sports WHERE id=#{id}") Row find(long id);
    @Select("SELECT id,code,name,enabled,version FROM matching_sports WHERE id=#{id} FOR SHARE") Row selectionLock(long id);
    class Row {public Long id;public String code;public String name;public boolean enabled;public long version;}
    @Select("SELECT id,code,name,enabled,version FROM matching_sports WHERE (#{all} OR enabled=TRUE) AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0) ORDER BY code,name,id LIMIT #{size} OFFSET #{offset}")
    List<Row> list(@Param("all") boolean all,@Param("keyword") String keyword,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM matching_sports WHERE (#{all} OR enabled=TRUE) AND (#{keyword}='' OR INSTR(CONVERT(code USING utf8mb4) COLLATE utf8mb4_bin,#{keyword})>0 OR INSTR(name,#{keyword})>0)")
    long count(@Param("all") boolean all,@Param("keyword") String keyword);
    @Insert("INSERT INTO matching_sports(code,name,enabled,version,created_at,updated_at) VALUES(#{r.code},#{r.name},FALSE,1,#{now},#{now})")
    @Options(useGeneratedKeys=true,keyProperty="r.id")
    void insert(@Param("r") Row row,@Param("now") Instant now);
    @Select("SELECT id,code,name,enabled,version FROM matching_sports WHERE id=#{id} FOR UPDATE") Row lock(long id);
    @Update("UPDATE matching_sports SET enabled=#{enabled},version=version+1,updated_at=#{now} WHERE id=#{id} AND version=#{version}")
    int state(@Param("id") long id,@Param("version") long version,@Param("enabled") boolean enabled,@Param("now") Instant now);
    @Insert("INSERT INTO matching_sport_events(sport_id,version,actor_id,action,reason,created_at,name_snapshot) SELECT #{sport},#{version},#{actor},#{action},#{reason},#{now},name FROM matching_sports WHERE id=#{sport}")
    void event(@Param("sport") long sport,@Param("version") long version,@Param("actor") long actor,@Param("action") String action,@Param("reason") String reason,@Param("now") Instant now);
}
