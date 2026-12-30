package com.competitionpartner.modules.user.mapper;

import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MatchingConsentMapper {
    record Stored(long version,boolean useSkills,boolean useCommonTime,boolean useGoals,boolean usePreferences,
                  boolean displaySkills,boolean displayCommonTime,boolean displayGoals,boolean displayPreferences) {}
    @Select("SELECT version,use_skills,use_common_time,use_goals,use_preferences,display_skills,display_common_time,display_goals,display_preferences FROM user_matching_consents WHERE user_id=#{actor}")
    Stored read(long actor);
    @Insert("""
        INSERT INTO user_matching_consents(user_id,version,use_skills,use_common_time,use_goals,use_preferences,
          display_skills,display_common_time,display_goals,display_preferences,updated_at)
        VALUES(#{actor},#{s.version},#{s.useSkills},#{s.useCommonTime},#{s.useGoals},#{s.usePreferences},
          #{s.displaySkills},#{s.displayCommonTime},#{s.displayGoals},#{s.displayPreferences},#{now})
        """)
    void insert(@Param("actor") long actor,@Param("s") Stored stored,@Param("now") Instant now);
    @Update("""
        UPDATE user_matching_consents SET version=#{s.version},use_skills=#{s.useSkills},use_common_time=#{s.useCommonTime},
          use_goals=#{s.useGoals},use_preferences=#{s.usePreferences},display_skills=#{s.displaySkills},
          display_common_time=#{s.displayCommonTime},display_goals=#{s.displayGoals},display_preferences=#{s.displayPreferences},updated_at=#{now}
        WHERE user_id=#{actor} AND version=#{expected}
        """)
    int update(@Param("actor") long actor,@Param("expected") long expected,@Param("s") Stored stored,@Param("now") Instant now);
    @Insert("INSERT INTO user_matching_consent_events(user_id,version,selection_json,created_at) VALUES(#{actor},#{version},#{selection},#{now})")
    void event(@Param("actor") long actor,@Param("version") long version,@Param("selection") String selection,@Param("now") Instant now);
}
