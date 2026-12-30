package com.competitionpartner.modules.matching.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

/** Goal codes only. Private reads are guarded by the existing independent GOALS use grant. */
@Mapper
public interface SportGoalFeatureMapper {
    @Select("SELECT code FROM team_submission_matching_tags WHERE submission_id=#{submission} AND kind='GOAL' ORDER BY code")
    List<String> submitted(long submission);

    @Select("""
        SELECT EXISTS(SELECT 1 FROM user_matching_consents c JOIN users u ON u.id=c.user_id
          WHERE c.user_id=#{actor} AND c.use_goals=TRUE AND u.status='ACTIVE' AND u.age_band='ADULT')
        """)
    boolean permitted(long actor);

    @Select("""
        SELECT t.code FROM user_preference_tags t
        JOIN user_matching_consents c ON c.user_id=t.user_id AND c.use_goals=TRUE
        JOIN users u ON u.id=t.user_id AND u.status='ACTIVE' AND u.age_band='ADULT'
        WHERE t.user_id=#{actor} AND t.kind='GOAL' ORDER BY t.code
        """)
    List<String> personal(long actor);
}
