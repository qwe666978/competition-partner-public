package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.skill.SkillCatalog;
import com.competitionpartner.modules.user.dto.MatchingProfileUpdate;
import com.competitionpartner.modules.user.dto.MatchingProfileUpdate.AvailabilitySlot;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.springframework.http.HttpStatus;

/** Compare weekly intervals only in the profile's one explicitly chosen IANA zone. */
public final class MatchingProfileValidation {
    private MatchingProfileValidation() {}
    private static final LocalDate MIN_DATE=LocalDate.of(1000,1,1),MAX_DATE=LocalDate.of(9999,12,31);
    public static void validate(MatchingProfileUpdate profile,Set<String> enabledSkillIds) {
        if (!ZoneId.getAvailableZoneIds().contains(profile.timeZone())) fail("TIME_ZONE_INVALID","请填写有效的IANA时区，例如Asia/Shanghai");
        if (profile.cooperationMode()!=null && !SkillCatalog.MODE_CODES.contains(profile.cooperationMode())) fail("COOPERATION_MODE_INVALID","请选择有效的合作方式，或留空");
        tags(profile.goals(),SkillCatalog.GOAL_CODES);
        tags(profile.cooperationPreferences(),SkillCatalog.PREFERENCE_CODES);
        Set<String> seen=new HashSet<>();
        for (var skill:profile.skills()) {
            if (!seen.add(skill.skillId())) fail("DUPLICATE_SKILL","同一技能只能填写一次");
            if (!enabledSkillIds.contains(skill.skillId())) fail("SKILL_UNAVAILABLE","技能不存在或已停用，请重新选择");
        }
        for (var slot:profile.availability()) {
            if (slot.startMinute()>=slot.endMinute()) fail("AVAILABILITY_INVALID","结束时间必须晚于开始时间；跨日时段请分两条填写");
            LocalDate from=lower(slot),to=upper(slot);
            if (from.isBefore(MIN_DATE) || to.isAfter(MAX_DATE) || from.isAfter(to)) fail("AVAILABILITY_DATE_INVALID","有效日期范围不正确");
            if (!hasWeekday(from,to,slot.weekday())) fail("AVAILABILITY_DATE_INVALID","有效日期内没有所选星期，请调整日期或星期");
        }
        for (int i=0;i<profile.availability().size();i++) {
            var left=profile.availability().get(i);
            for (int j=i+1;j<profile.availability().size();j++) {
                var right=profile.availability().get(j);
                if (overlaps(left,right)) fail("AVAILABILITY_OVERLAP","同一星期的时段在有效日期内有重复或重叠，请合并后保存");
            }
        }
    }
    private static void tags(List<String> values,Set<String> allowed) {
        if (new HashSet<>(values).size()!=values.size()) fail("DUPLICATE_PREFERENCE","同一目标或合作偏好只能填写一次");
        if (!allowed.containsAll(values)) fail("PREFERENCE_INVALID","请选择有效的目标与合作偏好");
    }
    private static LocalDate date(String value,LocalDate fallback) {
        if (value==null) return fallback;
        try { return LocalDate.parse(value); }
        catch (java.time.format.DateTimeParseException e) { fail("AVAILABILITY_DATE_INVALID","日期必须是有效的YYYY-MM-DD，未设置时请留空"); return null; }
    }
    private static LocalDate lower(AvailabilitySlot slot) { return date(slot.validFrom(),MIN_DATE); }
    private static LocalDate upper(AvailabilitySlot slot) { return date(slot.validTo(),MAX_DATE); }
    private static boolean hasWeekday(LocalDate from,LocalDate to,int weekday) {
        return !from.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(weekday))).isAfter(to);
    }
    private static boolean overlaps(AvailabilitySlot a,AvailabilitySlot b) {
        if (!a.weekday().equals(b.weekday()) || a.startMinute()>=b.endMinute() || b.startMinute()>=a.endMinute()) return false;
        LocalDate from=lower(a).isAfter(lower(b))?lower(a):lower(b);
        LocalDate to=upper(a).isBefore(upper(b))?upper(a):upper(b);
        return !from.isAfter(to) && hasWeekday(from,to,a.weekday());
    }
    private static void fail(String code,String message) { throw new ApiException(HttpStatus.BAD_REQUEST,code,message); }
}
