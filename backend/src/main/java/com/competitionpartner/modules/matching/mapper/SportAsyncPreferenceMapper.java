package com.competitionpartner.modules.matching.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

/** Only cooperation codes, with independent preference and sport-time use grants. */
@Mapper
public interface SportAsyncPreferenceMapper {
    @Select("SELECT code FROM team_submission_matching_tags WHERE submission_id=#{submission} AND kind='COOPERATION' ORDER BY code")
    List<String> submitted(long submission);
    @Select("""
        SELECT EXISTS(SELECT 1 FROM user_matching_consents c JOIN users u ON u.id=c.user_id
          WHERE c.user_id=#{actor} AND c.use_preferences=TRUE AND u.status='ACTIVE' AND u.age_band='ADULT')
        """)
    boolean permitted(long actor);
    @Select("""
        SELECT t.code FROM user_preference_tags t
        JOIN user_matching_consents c ON c.user_id=t.user_id AND c.use_preferences=TRUE
        JOIN user_sport_time_matching_consents s ON s.user_id=t.user_id AND s.use_for_matching=TRUE
        JOIN users u ON u.id=t.user_id AND u.status='ACTIVE' AND u.age_band='ADULT'
        WHERE t.user_id=#{actor} AND t.kind='COOPERATION' ORDER BY t.code
        """)
    List<String> personal(long actor);
}
