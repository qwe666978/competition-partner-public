package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.dto.GamePlatformConsentDtos.Consent;
import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface GamePlatformConsentMapper {
    @Select("SELECT version,use_for_matching FROM user_game_platform_matching_consents WHERE user_id=#{user}")
    Consent find(long user);

    @Select("SELECT COUNT(*) FROM user_game_platform_matching_consents c JOIN users u ON u.id=c.user_id WHERE c.user_id=#{user} AND c.use_for_matching=TRUE AND u.status='ACTIVE' AND u.age_band='ADULT'")
    int permitted(long user);

    @Insert("INSERT INTO user_game_platform_matching_consents(user_id,version,use_for_matching,updated_at) VALUES(#{user},1,#{use},#{now})")
    void insert(@Param("user") long user, @Param("use") boolean use, @Param("now") Instant now);

    @Update("UPDATE user_game_platform_matching_consents SET version=version+1,use_for_matching=#{use},updated_at=#{now} WHERE user_id=#{user} AND version=#{version}")
    int update(@Param("user") long user, @Param("version") long version, @Param("use") boolean use, @Param("now") Instant now);
}
