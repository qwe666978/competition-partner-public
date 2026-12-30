package com.competitionpartner.modules.user.dto;

import java.util.List;
import com.competitionpartner.modules.user.dto.MatchingProfileUpdate.AvailabilitySlot;

public record MatchingProfileResponse(long version,String timeZone,String cooperationMode,List<String> goals,
    List<String> cooperationPreferences,List<SelfReportedSkill> skills,List<AvailabilitySlot> availability) {

    public record SelfReportedSkill(String skillId,String domain,String code,String name,int level,String source) {}
}
