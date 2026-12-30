package com.competitionpartner.modules.matching.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface RecommendationPrivacyMapper {
    record Use(String field,long version,boolean enabled) {}
    record Stored(long version,boolean shareProject,boolean sharePosition,boolean shareLevel,boolean shareTime,boolean shareVenue,
                  long projectUseVersion,long positionUseVersion,long levelUseVersion,long timeUseVersion,long venueUseVersion) {}
    @Select("SELECT version,share_project,share_position,share_level,share_time,share_venue,project_use_version,position_use_version,level_use_version,time_use_version,venue_use_version FROM user_recommendation_sharing WHERE user_id=#{actor}")
    Stored read(long actor);
    @Select("""
        SELECT 'PROJECT' AS field,version,use_for_matching AS enabled FROM user_sport_matching_consents WHERE user_id=#{actor}
        UNION ALL SELECT 'POSITION',version,use_for_matching FROM user_sport_position_matching_consents WHERE user_id=#{actor}
        UNION ALL SELECT 'LEVEL',version,use_for_matching FROM user_sport_level_matching_consents WHERE user_id=#{actor}
        UNION ALL SELECT 'TIME',version,use_for_matching FROM user_sport_time_matching_consents WHERE user_id=#{actor}
        UNION ALL SELECT 'VENUE',version,use_for_matching FROM user_sport_venue_matching_consents WHERE user_id=#{actor}
        """)
    List<Use> uses(long actor);
    @Insert("INSERT INTO user_recommendation_sharing(user_id,version,share_project,share_position,share_level,share_time,share_venue,project_use_version,position_use_version,level_use_version,time_use_version,venue_use_version,updated_at) VALUES(#{actor},#{s.version},#{s.shareProject},#{s.sharePosition},#{s.shareLevel},#{s.shareTime},#{s.shareVenue},#{s.projectUseVersion},#{s.positionUseVersion},#{s.levelUseVersion},#{s.timeUseVersion},#{s.venueUseVersion},#{now})")
    void insert(@Param("actor") long actor,@Param("s") Stored stored,@Param("now") Instant now);
    @Update("UPDATE user_recommendation_sharing SET version=#{s.version},share_project=#{s.shareProject},share_position=#{s.sharePosition},share_level=#{s.shareLevel},share_time=#{s.shareTime},share_venue=#{s.shareVenue},project_use_version=#{s.projectUseVersion},position_use_version=#{s.positionUseVersion},level_use_version=#{s.levelUseVersion},time_use_version=#{s.timeUseVersion},venue_use_version=#{s.venueUseVersion},updated_at=#{now} WHERE user_id=#{actor} AND version=#{expected}")
    int update(@Param("actor") long actor,@Param("expected") long expected,@Param("s") Stored stored,@Param("now") Instant now);
    @Select("SELECT use_for_matching=TRUE AND display_summary=TRUE FROM user_cooperation_preferences WHERE user_id=#{actor}") Boolean cooperationShared(long actor);
    @Select("SELECT use_for_matching=TRUE AND display_summary=TRUE FROM user_location_preferences WHERE user_id=#{actor}") Boolean locationShared(long actor);
    @Select("SELECT use_for_matching=TRUE AND display_summary=TRUE FROM experience_matching_settings WHERE user_id=#{actor}") Boolean experienceShared(long actor);
}
