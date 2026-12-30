package com.competitionpartner.modules.matching.mapper;

import com.competitionpartner.modules.user.mapper.PersonalGameRegionMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 本人填写状态的只读投影。查询只取是否存在和是否仍有效，不搬运技能、日程、场地名称或等级。 */
@Mapper
public interface MatchingSetupMapper {
    record Basics(boolean skills, boolean availability, boolean goals, boolean preferences,
                  boolean allowSkills, boolean allowTime, boolean allowGoals, boolean allowPreferences) {}
    @Select("""
        SELECT EXISTS(SELECT 1 FROM user_skills WHERE user_id=#{user}) AS skills,
          EXISTS(SELECT 1 FROM user_availability WHERE user_id=#{user}) AS availability,
          EXISTS(SELECT 1 FROM user_preference_tags WHERE user_id=#{user} AND kind='GOAL') AS goals,
          EXISTS(SELECT 1 FROM user_preference_tags WHERE user_id=#{user} AND kind='COOPERATION') AS preferences,
          COALESCE(c.use_skills,0) AS allow_skills, COALESCE(c.use_common_time,0) AS allow_time,
          COALESCE(c.use_goals,0) AS allow_goals, COALESCE(c.use_preferences,0) AS allow_preferences
        FROM users u LEFT JOIN user_matching_consents c ON c.user_id=u.id WHERE u.id=#{user}
        """)
    Basics basics(long user);

    record General(boolean cooperation, boolean allowMode, boolean city, boolean staleCity, boolean allowCity) {}
    @Select("""
        SELECT COALESCE(p.mode<>'UNKNOWN',0) AS cooperation, COALESCE(p.use_for_matching,0) AS allow_mode,
          COALESCE(l.mode<>'UNKNOWN',0) AS city,
          EXISTS(SELECT 1 FROM user_location_cities c JOIN matching_cities m ON m.id=c.city_id
                 WHERE c.user_id=u.id AND NOT m.enabled) AS stale_city,
          COALESCE(l.use_for_matching,0) AS allow_city
        FROM users u LEFT JOIN user_cooperation_preferences p ON p.user_id=u.id
          LEFT JOIN user_location_preferences l ON l.user_id=u.id WHERE u.id=#{user}
        """)
    General general(long user);

    record Sport(String mode, boolean stale, boolean allowSport, boolean allowPosition,
                 boolean allowLevel, boolean allowVenue, boolean allowTime) {}
    @Select("""
        SELECT COALESCE(p.mode,'UNKNOWN') AS mode,
          EXISTS(SELECT 1 FROM user_sport_choices c JOIN matching_sports m ON m.id=c.sport_id
                 WHERE c.user_id=u.id AND NOT m.enabled) AS stale,
          COALESCE(s.use_for_matching,0) AS allow_sport, COALESCE(po.use_for_matching,0) AS allow_position,
          COALESCE(l.use_for_matching,0) AS allow_level, COALESCE(v.use_for_matching,0) AS allow_venue,
          COALESCE(t.use_for_matching,0) AS allow_time
        FROM users u LEFT JOIN user_sport_preferences p ON p.user_id=u.id
          LEFT JOIN user_sport_matching_consents s ON s.user_id=u.id
          LEFT JOIN user_sport_position_matching_consents po ON po.user_id=u.id
          LEFT JOIN user_sport_level_matching_consents l ON l.user_id=u.id
          LEFT JOIN user_sport_venue_matching_consents v ON v.user_id=u.id
          LEFT JOIN user_sport_time_matching_consents t ON t.user_id=u.id
        WHERE u.id=#{user}
        """)
    Sport sport(long user);

    // 限定每种历史的最大读取量。超过一页只提示查看原记录，不能拿第一页代表全部。
    record Saved(String mode, boolean usable) {}
    String SPORT_SELECTED = """
        EXISTS(SELECT 1 FROM user_sport_choices c JOIN user_sport_preferences p ON p.user_id=c.user_id
               WHERE c.user_id=a.user_id AND c.sport_id=a.sport_id AND p.mode='SELECTED')
        """;
    @Select("SELECT a.mode, (s.enabled AND " + SPORT_SELECTED + """
          AND NOT EXISTS(SELECT 1 FROM user_sport_position_choices c JOIN matching_sport_positions m
             ON m.id=c.position_id AND m.sport_id=c.sport_id
             WHERE c.user_id=a.user_id AND c.sport_id=a.sport_id AND NOT m.enabled)) AS usable
        FROM user_sport_position_preferences a JOIN matching_sports s ON s.id=a.sport_id
        WHERE a.user_id=#{user} AND a.mode<>'UNKNOWN' LIMIT 21
        """)
    List<Saved> positions(long user);

    @Select("SELECT a.mode, (s.enabled AND COALESCE(l.enabled,0) AND " + SPORT_SELECTED + """
        ) AS usable FROM user_sport_level_preferences a JOIN matching_sports s ON s.id=a.sport_id
          LEFT JOIN matching_sport_level_scales l ON l.id=a.scale_id AND l.sport_id=a.sport_id
        WHERE a.user_id=#{user} AND a.mode<>'UNKNOWN' LIMIT 21
        """)
    List<Saved> levels(long user);

    @Select("""
        SELECT a.mode, (m.enabled AND NOT EXISTS(
          SELECT 1 FROM user_sport_venue_choices c JOIN matching_sport_venues v ON v.id=c.venue_id AND v.city_id=c.city_id
          WHERE c.user_id=a.user_id AND c.city_id=a.city_id AND NOT v.enabled)) AS usable
        FROM user_sport_venue_preferences a JOIN matching_cities m ON m.id=a.city_id
        WHERE a.user_id=#{user} AND a.mode<>'UNKNOWN' LIMIT 21
        """)
    List<Saved> venues(long user);

    record Game(String mode, boolean stale) {}
    @Select("""
        SELECT COALESCE(p.mode,'UNKNOWN') AS mode,
          EXISTS(SELECT 1 FROM user_game_choices c JOIN matching_games g ON g.id=c.game_id
                 WHERE c.user_id=u.id AND NOT g.enabled) AS stale
        FROM users u LEFT JOIN user_game_preferences p ON p.user_id=u.id WHERE u.id=#{user}
        """)
    Game game(long user);

    @Select("""
        SELECT a.mode, (g.enabled AND EXISTS(
          SELECT 1 FROM user_game_choices c JOIN user_game_preferences p ON p.user_id=c.user_id
          WHERE c.user_id=a.user_id AND c.game_id=a.game_id AND p.mode='SELECTED')
          AND NOT EXISTS(SELECT 1 FROM user_game_platform_choices c JOIN matching_game_platforms m
            ON m.id=c.platform_id AND m.game_id=c.game_id
            WHERE c.user_id=a.user_id AND c.game_id=a.game_id AND NOT m.enabled)) AS usable
        FROM user_game_platform_preferences a JOIN matching_games g ON g.id=a.game_id
        WHERE a.user_id=#{user} AND a.mode<>'UNKNOWN' LIMIT 21
        """)
    List<Saved> platforms(long user);

    @Select("SELECT a.mode, (g.enabled AND p.enabled AND a.platform_id IN (" + PersonalGameRegionMapper.SELECTED + """
        ) AND NOT EXISTS(SELECT 1 FROM user_game_region_choices c JOIN matching_game_regions r
          ON r.id=c.region_id AND r.platform_id=c.platform_id
          WHERE c.user_id=a.user_id AND c.platform_id=a.platform_id AND NOT r.enabled)) AS usable
        FROM user_game_region_preferences a JOIN matching_game_platforms p ON p.id=a.platform_id
          JOIN matching_games g ON g.id=p.game_id
        WHERE a.user_id=#{user} AND a.mode<>'UNKNOWN' LIMIT 21
        """)
    List<Saved> regions(long user);

    record Player(boolean selectable, boolean roleFilled, boolean validRoles, boolean rankFilled, boolean validSeason) {}
    // 与本人电竞档案使用同一套区服选择关系。历史区服或过季段位不能证明当前已填写。
    @Select("SELECT (g.enabled AND p.enabled AND r.enabled AND " + EsportsProfileMapper.SELECTED + """
        ) AS selectable, (COALESCE(u.role_mode,'UNKNOWN')<>'UNKNOWN') AS role_filled,
        NOT EXISTS(SELECT 1 FROM user_esports_roles a JOIN esports_roles e ON e.id=a.role_id
                   WHERE a.user_id=#{user} AND a.region_id=r.id AND NOT e.enabled) AS valid_roles,
        (u.tier IS NOT NULL) AS rank_filled, COALESCE(s.enabled,0) AS valid_season
        """ + EsportsProfileMapper.PARENTS + """
        LEFT JOIN user_esports_profiles u ON u.user_id=#{user} AND u.region_id=r.id
        LEFT JOIN esports_seasons s ON s.id=u.season_id AND s.game_id=g.id
        WHERE """ + " " + EsportsProfileMapper.SELECTED + " OR u.role_mode<>'UNKNOWN' OR u.season_id IS NOT NULL")
    List<Player> players(long user);
}
