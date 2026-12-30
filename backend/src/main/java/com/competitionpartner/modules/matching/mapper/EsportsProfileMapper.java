package com.competitionpartner.modules.matching.mapper;

import com.competitionpartner.modules.matching.dto.EsportsDtos.*;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface EsportsProfileMapper {
    record Saved(long version,Mode roleMode,Long seasonId,Long tier) {}
    record Tier(long seasonId,long tier) {}
    record Parent(long gameId,long platformId) {}

    String PARENTS="""
        FROM matching_game_regions r JOIN matching_game_platforms p ON p.id=r.platform_id
        JOIN matching_games g ON g.id=p.game_id
        """;
    String SELECTED="""
        EXISTS(SELECT 1 FROM user_game_region_choices rc
          JOIN user_game_platform_choices pc ON pc.user_id=rc.user_id AND pc.platform_id=rc.platform_id
          JOIN user_game_choices gc ON gc.user_id=rc.user_id AND gc.game_id=pc.game_id
          WHERE rc.user_id=#{user} AND rc.region_id=r.id)
        """;
    @Select("""
        SELECT CAST(g.id AS CHAR) game_id,g.name game,p.name platform,CAST(r.id AS CHAR) region_id,r.name region,
        (r.enabled AND p.enabled AND g.enabled AND
        """+SELECTED+") selectable "+PARENTS+" WHERE "+SELECTED+"""
        OR EXISTS(SELECT 1 FROM user_esports_profiles u WHERE u.user_id=#{user} AND u.region_id=r.id
          AND (u.role_mode<>'UNKNOWN' OR u.season_id IS NOT NULL)) ORDER BY g.name,p.name,r.name,r.id
        """)
    List<Context> contexts(long user);
    @Select("SELECT g.id game_id,p.id platform_id "+PARENTS+" WHERE r.id=#{region}")
    Parent parent(long region);
    @Select("SELECT version,role_mode,season_id,tier FROM user_esports_profiles WHERE user_id=#{user} AND region_id=#{region}")
    Saved own(long user,long region);
    // Separate projections ensure a role grant does not also load a player's rank.
    @Select("SELECT role_mode FROM user_esports_profiles WHERE user_id=#{user} AND region_id=#{region}")
    Mode mode(long user,long region);
    @Select("SELECT season_id,tier FROM user_esports_profiles WHERE user_id=#{user} AND region_id=#{region} AND season_id IS NOT NULL")
    Tier tier(long user,long region);
    @Select("""
        SELECT CAST(r.id AS CHAR) id,r.name,r.enabled FROM user_esports_roles u
        JOIN esports_roles r ON r.id=u.role_id WHERE u.user_id=#{user} AND u.region_id=#{region} ORDER BY r.id
        """)
    List<NamedRole> roles(long user,long region);
    @Insert("""
        INSERT INTO user_esports_profiles(user_id,region_id,platform_id,game_id,version,role_mode,season_id,tier)
        VALUES(#{user},#{region},#{parent.platformId},#{parent.gameId},1,#{input.roleMode},#{input.seasonId},#{input.tier})
        ON DUPLICATE KEY UPDATE version=version+1,role_mode=#{input.roleMode},season_id=#{input.seasonId},tier=#{input.tier}
        """)
    void put(long user,long region,Parent parent,ProfileInput input);
    @Delete("DELETE FROM user_esports_roles WHERE user_id=#{user} AND region_id=#{region}")
    void clear(long user,long region);
    @Insert("INSERT INTO user_esports_roles(user_id,region_id,game_id,role_id) VALUES(#{user},#{region},#{game},#{role})")
    void add(long user,long region,long game,long role);
}
