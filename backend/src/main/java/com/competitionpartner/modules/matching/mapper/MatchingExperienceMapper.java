package com.competitionpartner.modules.matching.mapper;

import org.apache.ibatis.annotations.*;

/** Minimal internal facts. Never selects experience text, awards, evidence or other users. */
@Mapper
public interface MatchingExperienceMapper {
    @Select("SELECT s.use_for_matching FROM experience_matching_settings s JOIN users u ON u.id=s.user_id "
        + "WHERE s.user_id=#{actor} AND u.status='ACTIVE' AND u.age_band='ADULT'")
    Boolean permitted(long actor);

    @Select("SELECT CASE WHEN COUNT(*)>0 THEN COUNT(*) "
        + "WHEN EXISTS(SELECT 1 FROM experience_matching_zero_domains z "
        + "WHERE z.user_id=#{actor} AND z.category_code=#{category}) THEN 0 ELSE NULL END "
        + "FROM experiences e JOIN experience_revisions r ON r.experience_id=e.id AND r.revision_no=e.version "
        + "WHERE e.owner_id=#{actor} AND r.category_code=#{category} AND r.source_type='USER_CLAIM'")
    @Options(useCache=false,flushCache=Options.FlushCachePolicy.TRUE)
    Long currentCount(@Param("actor") long actor,@Param("category") String category);
}
