package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.dto.InvitationSettingsDtos.Settings;
import org.apache.ibatis.annotations.*;

@Mapper
public interface InvitationSettingsMapper {
    @Select("SELECT team_invitations_enabled AS enabled,invitation_settings_version AS version FROM user_profiles WHERE user_id=#{actor}")
    Settings read(long actor);
    @Update("UPDATE user_profiles SET team_invitations_enabled=#{enabled},invitation_settings_version=invitation_settings_version+1 WHERE user_id=#{actor} AND invitation_settings_version=#{version}")
    int update(@Param("actor") long actor,@Param("version") long version,@Param("enabled") boolean enabled);
}
