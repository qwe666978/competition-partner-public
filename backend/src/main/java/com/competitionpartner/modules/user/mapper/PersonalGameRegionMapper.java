package com.competitionpartner.modules.user.mapper;
import com.competitionpartner.modules.user.dto.PersonalGameRegionDtos.Mode;
import com.competitionpartner.modules.user.dto.PersonalGameRegionDtos.Region;
import com.competitionpartner.modules.user.dto.PersonalGameRegionDtos.Parent;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface PersonalGameRegionMapper {
 record MatchChoice(long id,boolean enabled) {}
 @Select("SELECT EXISTS(SELECT 1 FROM matching_game_regions r JOIN matching_game_platforms p ON p.id=r.platform_id JOIN matching_games g ON g.id=p.game_id WHERE r.id=#{region} AND p.id=#{platform} AND r.enabled AND p.enabled AND g.enabled)")
 boolean matchingRequirementEnabled(@Param("platform")long platform,@Param("region")long region);
 @Select("SELECT r.id,r.enabled FROM user_game_region_choices c JOIN matching_game_regions r ON r.id=c.region_id AND r.platform_id=c.platform_id WHERE c.user_id=#{user} AND c.platform_id=#{platform} ORDER BY r.id")
 List<MatchChoice> matchingChoices(@Param("user")long user,@Param("platform")long platform);
 record Row(long version,Mode mode) {}
 String SELECTED="SELECT c.platform_id FROM user_game_platform_choices c JOIN user_game_platform_preferences p ON p.user_id=c.user_id AND p.game_id=c.game_id JOIN user_game_choices g ON g.user_id=c.user_id AND g.game_id=c.game_id JOIN user_game_preferences u ON u.user_id=c.user_id WHERE c.user_id=#{user} AND p.mode='SELECTED' AND u.mode='SELECTED'";
 String CONTEXTS="(SELECT platform_id FROM user_game_region_preferences WHERE user_id=#{user} UNION "+SELECTED+")";
 @Select("SELECT platform_id FROM "+CONTEXTS+" x ORDER BY platform_id LIMIT 20 OFFSET #{offset}") List<Long> contexts(@Param("user")long user,@Param("offset")long offset);
 @Select("SELECT COUNT(*) FROM "+CONTEXTS+" x") long contextCount(long user);
 @Select("SELECT EXISTS(SELECT 1 FROM ("+SELECTED+") x WHERE platform_id=#{platform})") boolean selected(@Param("user")long user,@Param("platform")long platform);
 @Select("SELECT version,mode FROM user_game_region_preferences WHERE user_id=#{user} AND platform_id=#{platform}") Row find(@Param("user")long user,@Param("platform")long platform);
 @Select("SELECT CAST(p.id AS CHAR) id,CAST(p.game_id AS CHAR) game_id,p.code,p.name,(p.enabled AND g.enabled) enabled FROM matching_game_platforms p JOIN matching_games g ON g.id=p.game_id WHERE p.id=#{platform}") Parent parent(long platform);
 @Select("SELECT CAST(r.id AS CHAR) id,r.code,r.name,r.enabled FROM user_game_region_choices c JOIN matching_game_regions r ON r.id=c.region_id AND r.platform_id=c.platform_id WHERE c.user_id=#{user} AND c.platform_id=#{platform} ORDER BY r.id") List<Region> choices(@Param("user")long user,@Param("platform")long platform);
 @Select("SELECT enabled FROM matching_game_regions WHERE id=#{region} AND platform_id=#{platform} FOR SHARE") Boolean selectionLock(@Param("platform")long platform,@Param("region")long region);
 @Insert("INSERT INTO user_game_region_preferences(user_id,platform_id,version,mode,updated_at) VALUES(#{user},#{platform},1,#{mode},#{now})") void insert(@Param("user")long user,@Param("platform")long platform,@Param("mode")Mode mode,@Param("now")Instant now);
 @Update("UPDATE user_game_region_preferences SET version=version+1,mode=#{mode},updated_at=#{now} WHERE user_id=#{user} AND platform_id=#{platform} AND version=#{version}") int update(@Param("user")long user,@Param("platform")long platform,@Param("version")long version,@Param("mode")Mode mode,@Param("now")Instant now);
 @Delete("DELETE FROM user_game_region_choices WHERE user_id=#{user} AND platform_id=#{platform}") void clear(@Param("user")long user,@Param("platform")long platform);
 @Insert("INSERT INTO user_game_region_choices(user_id,platform_id,region_id) VALUES(#{user},#{platform},#{region})") void add(@Param("user")long user,@Param("platform")long platform,@Param("region")long region);
}
