package com.competitionpartner.modules.resume.mapper;

import com.competitionpartner.modules.resume.dto.ExperienceMatchingSettingsDtos.Category;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ExperienceMatchingSettingsMapper {
    record Stored(long version, boolean useForMatching, boolean displaySummary) {}
    record DomainCount(Category categoryCode, long count) {}
    record SavedRequest(String requestHash, String responseJson) {}
    @Select("SELECT version,use_for_matching,display_summary FROM experience_matching_settings WHERE user_id=#{actor}")
    Stored read(long actor);
    @Select("SELECT category_code FROM experience_matching_zero_domains WHERE user_id=#{actor} ORDER BY category_code")
    List<Category> zeros(long actor);
    @Select("SELECT r.category_code,COUNT(*) AS count FROM experiences e JOIN experience_revisions r ON r.experience_id=e.id AND r.revision_no=e.version WHERE e.owner_id=#{actor} AND r.source_type='USER_CLAIM' GROUP BY r.category_code")
    @Options(useCache=false,flushCache=Options.FlushCachePolicy.TRUE)
    List<DomainCount> counts(long actor);
    @Insert("INSERT INTO experience_matching_settings(user_id,version,use_for_matching,display_summary,updated_at) VALUES(#{actor},#{s.version},#{s.useForMatching},#{s.displaySummary},#{now})")
    void insert(@Param("actor") long actor,@Param("s") Stored stored,@Param("now") Instant now);
    @Update("UPDATE experience_matching_settings SET version=#{s.version},use_for_matching=#{s.useForMatching},display_summary=#{s.displaySummary},updated_at=#{now} WHERE user_id=#{actor} AND version=#{expected}")
    int update(@Param("actor") long actor,@Param("expected") long expected,@Param("s") Stored stored,@Param("now") Instant now);
    @Delete("DELETE FROM experience_matching_zero_domains WHERE user_id=#{actor}") void clearZeros(long actor);
    @Insert("INSERT INTO experience_matching_zero_domains(user_id,category_code) VALUES(#{actor},#{category})")
    void addZero(@Param("actor") long actor,@Param("category") Category category);
    @Delete("DELETE FROM experience_matching_zero_domains WHERE user_id=#{actor} AND category_code=#{category}")
    int removeZero(@Param("actor") long actor,@Param("category") Category category);
    @Insert("INSERT INTO experience_matching_events(user_id,version,event_kind,invalidated_domain,use_for_matching,display_summary,zero_domains_json,recorded_at) VALUES(#{actor},#{s.version},#{kind},#{domain},#{s.useForMatching},#{s.displaySummary},#{zeros},#{now})")
    void event(@Param("actor") long actor,@Param("s") Stored stored,@Param("kind") String kind,
               @Param("domain") Category invalidatedDomain,@Param("zeros") String zeroDomainsJson,@Param("now") Instant now);
    @Select("SELECT request_hash,response_json FROM experience_matching_requests WHERE user_id=#{actor} AND request_key=#{key}")
    SavedRequest request(@Param("actor") long actor,@Param("key") String key);
    @Insert("INSERT INTO experience_matching_requests(user_id,request_key,request_hash,response_json,recorded_at) VALUES(#{actor},#{key},#{hash},#{json},#{now})")
    void remember(@Param("actor") long actor,@Param("key") String key,@Param("hash") String hash,@Param("json") String json,@Param("now") Instant now);
}
