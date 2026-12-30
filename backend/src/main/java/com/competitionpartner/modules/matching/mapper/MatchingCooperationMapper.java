package com.competitionpartner.modules.matching.mapper;

import com.competitionpartner.modules.user.dto.PersonalCooperationDtos.Mode;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MatchingCooperationMapper {
    @Select("SELECT use_for_matching FROM user_cooperation_preferences WHERE user_id=#{actor}")
    Boolean permitted(long actor);
    @Select("SELECT mode FROM user_cooperation_preferences WHERE user_id=#{actor} AND use_for_matching=TRUE")
    Mode authorizedMode(long actor);
}
