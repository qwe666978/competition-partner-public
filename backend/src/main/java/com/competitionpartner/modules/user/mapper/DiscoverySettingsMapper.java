package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.dto.DiscoverySettingsDtos.Settings;
import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface DiscoverySettingsMapper {
    @Select("SELECT discoverable AS enabled,discovery_version AS version FROM user_profiles WHERE user_id=#{actor}")
    Settings read(long actor);
    @Update("""
        UPDATE user_profiles SET discoverable=#{enabled},discovery_version=discovery_version+1,discovery_updated_at=#{now}
        WHERE user_id=#{actor} AND discovery_version=#{version}
        """)
    int update(@Param("actor") long actor,@Param("version") long version,@Param("enabled") boolean enabled,@Param("now") Instant now);
    @Insert("INSERT INTO user_discovery_events(user_id,version,enabled,created_at) VALUES(#{actor},#{version},#{enabled},#{now})")
    void event(@Param("actor") long actor,@Param("version") long version,@Param("enabled") boolean enabled,@Param("now") Instant now);
}
