package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.domain.TimeMatch;
import com.competitionpartner.modules.matching.mapper.SportAsyncPreferenceMapper;
import com.competitionpartner.modules.skill.SkillCatalog;
import com.competitionpartner.modules.team.dto.PositionTimeDtos.SyncMode;
import com.competitionpartner.modules.team.dto.PositionTimeDtos.Rule;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.team.service.PositionTimeValidation;
import com.competitionpartner.modules.user.mapper.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Self-only time checks and internal feature against a frozen declaration, never teammate schedules. */
@Service
public class SportTimeMatchingService {
    private final PositionTimeMapper requirements;
    private final TeamScheduleMapper schedules;
    private final SportTimeConsentMapper consents;
    private final SportTimeProfileMapper profiles;
    private final SportAsyncPreferenceMapper async;
    public SportTimeMatchingService(PositionTimeMapper requirements,TeamScheduleMapper schedules,SportTimeConsentMapper consents,SportTimeProfileMapper profiles,SportAsyncPreferenceMapper async){
        this.requirements=requirements;this.schedules=schedules;this.consents=consents;this.profiles=profiles;
        this.async=async;
    }
    public HardCheck check(long actor,long submission,long position,HardState project,Instant now,Instant recruitmentClose,Instant registrationClose){
        return check(actor,submission,position,project,now,recruitmentClose,registrationClose,true,false);
    }
    public HardCheck recommendationCheck(long actor,long submission,long position,HardState project,Instant now,Instant recruitmentClose,Instant registrationClose,boolean allowPrivate){return check(actor,submission,position,project,now,recruitmentClose,registrationClose,allowPrivate,true);}
    private HardCheck check(long actor,long submission,long position,HardState project,Instant now,Instant recruitmentClose,Instant registrationClose,boolean allowPrivate,boolean recommendation){
        try{
            var rule=PositionTimeValidation.normalize(PositionTimeValidation.orUnknown(requirements.submitted(submission,position)));
            if(rule.syncMode()==SyncMode.NOT_REQUIRED)return result(HardState.PASS);
            if(recommendation && rule.syncMode()==SyncMode.REQUIRED && !rule.hardMinimum())return result(HardState.PASS);
            if(rule.syncMode()!=SyncMode.REQUIRED || !rule.hardMinimum() || !allowPrivate)return result(HardState.UNKNOWN);
            var calculated=calculate(actor,submission,project,now,recruitmentClose,registrationClose,rule);
            return result(calculated==null?HardState.UNKNOWN:calculated.hardState());
        }catch(ApiException | IllegalArgumentException | DateTimeException e){return result(HardState.UNKNOWN);}
    }

    /** Internal T only, after all known hard failures have been filtered in the caller's read snapshot. */
    @Transactional(propagation=Propagation.MANDATORY)
    public BigDecimal feature(long actor,long submission,long position,HardState project,Instant now,Instant recruitmentClose,Instant registrationClose){
        if(project!=HardState.PASS)return null;
        try{
            var rule=PositionTimeValidation.normalize(PositionTimeValidation.orUnknown(requirements.submitted(submission,position)));
            if(rule.syncMode()==SyncMode.NOT_REQUIRED)return asynchronous(actor,submission,now,recruitmentClose,registrationClose);
            if(rule.syncMode()!=SyncMode.REQUIRED || rule.weeklyHours()==null)return null;
            var calculated=calculate(actor,submission,project,now,recruitmentClose,registrationClose,rule);
            return calculated==null || calculated.hardState()==HardState.FAIL?null:calculated.timeFeature();
        }catch(ApiException | IllegalArgumentException | DateTimeException e){return null;}
    }

    public BigDecimal recommendationFeature(long actor,long submission,long position,HardState project,Instant now,Instant recruitmentClose,Instant registrationClose,boolean allowPrivate,boolean allowPreferences){
        if(!allowPrivate)return null;var rule=PositionTimeValidation.orUnknown(requirements.submitted(submission,position));
        if(rule.syncMode()==SyncMode.NOT_REQUIRED && !allowPreferences)return null;
        return feature(actor,submission,position,project,now,recruitmentClose,registrationClose);
    }
    private BigDecimal asynchronous(long actor,long submission,Instant now,Instant recruitmentClose,Instant registrationClose){
        if(now==null || recruitmentClose==null || registrationClose==null || !now.isBefore(recruitmentClose) || !now.isBefore(registrationClose))return null;
        if(!acceptsAsync(async.submitted(submission)))return null;
        if(consents.permitted(actor)!=1 || !async.permitted(actor))return null;
        if(!acceptsAsync(async.personal(actor)))return null;
        return new CommonTimeCalculator().evaluate(new TimeMatch.Request(now,recruitmentClose,registrationClose,null,null,
            new TimeMatch.Requirement(null,false,false,true,true))).timeFeature();
    }
    private static boolean acceptsAsync(List<String> codes){
        return codes!=null && !codes.isEmpty() && codes.size()<=SkillCatalog.PREFERENCE_CODES.size()
            && codes.stream().allMatch(c->c!=null && SkillCatalog.PREFERENCE_CODES.contains(c))
            && codes.stream().distinct().count()==codes.size() && codes.contains("ASYNC");
    }

    private TimeMatch.Result calculate(long actor,long submission,HardState project,Instant now,Instant recruitmentClose,Instant registrationClose,Rule rule){
        if(project!=HardState.PASS || recruitmentClose==null || registrationClose==null || !now.isBefore(recruitmentClose) || !now.isBefore(registrationClose))return null;
        var teamZone=schedules.submittedZone(submission);if(teamZone==null)return null;
        var teamSlots=schedules.submittedSlots(submission);if(teamSlots.isEmpty())return null;
        var team=new TimeMatch.Schedule(ZoneId.of(teamZone),teamSlots.stream().map(s->slot(s.weekday(),s.startMinute(),s.endMinute(),s.validFrom(),s.validTo())).toList());
        if(consents.permitted(actor)!=1)return null;
        String zone=profiles.zone(actor);if(zone==null)return null;
        var personal=new TimeMatch.Schedule(ZoneId.of(zone),profiles.slots(actor).stream().map(s->slot(s.weekday(),s.startMinute(),s.endMinute(),s.validFrom(),s.validTo())).toList());
        var request=new TimeMatch.Request(now,recruitmentClose,registrationClose,personal,team,new TimeMatch.Requirement(rule.weeklyHours(),rule.hardMinimum(),true,false,false));
        return new CommonTimeCalculator().evaluate(request);
    }
    private static TimeMatch.Slot slot(int day,int from,int to,String first,String last){return new TimeMatch.Slot(day,from,to,first==null?null:LocalDate.parse(first),last==null?null:LocalDate.parse(last));}
    private static HardCheck result(HardState state){return new HardCheck("SPORT_TIME",state);}
}
