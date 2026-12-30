package com.competitionpartner.modules.matching.mapper;

import com.competitionpartner.modules.matching.dto.EsportsDtos.Field;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface EsportsPermissionMapper {
    record Source(Field feature,long version,boolean allowed,boolean displayable) {}
    record GrantRow(Field feature,long sourceVersion,boolean shareSummary) {}
    @Select("""
        SELECT 'GAME' feature,version,use_for_matching allowed,TRUE displayable FROM user_game_matching_consents WHERE user_id=#{user}
        UNION ALL SELECT 'PLATFORM',version,use_for_matching,TRUE FROM user_game_platform_matching_consents WHERE user_id=#{user}
        UNION ALL SELECT 'REGION',version,use_for_matching,TRUE FROM user_game_region_matching_consents WHERE user_id=#{user}
        UNION ALL SELECT 'TIME',version,use_common_time,display_common_time FROM user_matching_consents WHERE user_id=#{user}
        UNION ALL SELECT 'GOAL',version,use_goals,display_goals FROM user_matching_consents WHERE user_id=#{user}
        UNION ALL SELECT 'COMMUNICATION',version,use_preferences,display_preferences FROM user_matching_consents WHERE user_id=#{user}
        """)
    List<Source> sources(long user);
    @Select("SELECT feature,source_version,share_summary FROM user_esports_grants WHERE user_id=#{user}")
    List<GrantRow> grants(long user);
    @Select("SELECT COALESCE(MAX(version),0) FROM user_esports_permissions WHERE user_id=#{user}")
    long version(long user);
    @Insert("INSERT INTO user_esports_permissions(user_id,version) VALUES(#{user},1) ON DUPLICATE KEY UPDATE version=version+1")
    void bump(long user);
    @Delete("DELETE FROM user_esports_grants WHERE user_id=#{user}")
    void clear(long user);
    @Insert("INSERT INTO user_esports_grants(user_id,feature,source_version,share_summary) VALUES(#{user},#{field},#{source},#{share})")
    void grant(long user,Field field,long source,boolean share);
    @Select("SELECT code FROM user_preference_tags WHERE user_id=#{user} AND kind='COOPERATION' ORDER BY code")
    List<String> preferences(long user);
}
