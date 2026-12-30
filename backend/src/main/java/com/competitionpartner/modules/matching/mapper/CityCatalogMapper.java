package com.competitionpartner.modules.matching.mapper;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CityCatalogMapper {
    @Select("SELECT id,region_name,city_name,enabled,version FROM matching_cities WHERE id=#{id}") Row find(long id);
    @Select("SELECT id,region_name,city_name,enabled,version FROM matching_cities WHERE id=#{id} FOR SHARE") Row selectionLock(long id);
    class Row {public Long id;public String regionName;public String cityName;public boolean enabled;public long version;}
    @Select("SELECT id,region_name,city_name,enabled,version FROM matching_cities WHERE (#{all} OR enabled=TRUE) AND (#{keyword}='' OR INSTR(region_name,#{keyword})>0 OR INSTR(city_name,#{keyword})>0) ORDER BY region_name,city_name,id LIMIT #{size} OFFSET #{offset}")
    List<Row> list(@Param("all") boolean all,@Param("keyword") String keyword,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM matching_cities WHERE (#{all} OR enabled=TRUE) AND (#{keyword}='' OR INSTR(region_name,#{keyword})>0 OR INSTR(city_name,#{keyword})>0)")
    long count(@Param("all") boolean all,@Param("keyword") String keyword);
    @Insert("INSERT INTO matching_cities(region_name,city_name,enabled,version,created_at,updated_at) VALUES(#{r.regionName},#{r.cityName},FALSE,1,#{now},#{now})")
    @Options(useGeneratedKeys=true,keyProperty="r.id")
    void insert(@Param("r") Row row,@Param("now") Instant now);
    @Select("SELECT id,region_name,city_name,enabled,version FROM matching_cities WHERE id=#{id} FOR UPDATE") Row lock(long id);
    @Update("UPDATE matching_cities SET enabled=#{enabled},version=version+1,updated_at=#{now} WHERE id=#{id} AND version=#{version}")
    int state(@Param("id") long id,@Param("version") long version,@Param("enabled") boolean enabled,@Param("now") Instant now);
    @Insert("INSERT INTO matching_city_events(city_id,version,actor_id,action,reason,created_at) VALUES(#{city},#{version},#{actor},#{action},#{reason},#{now})")
    void event(@Param("city") long city,@Param("version") long version,@Param("actor") long actor,@Param("action") String action,@Param("reason") String reason,@Param("now") Instant now);
}
