package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.domain.TimeMatch;
import com.competitionpartner.modules.matching.dto.EsportsDtos.Field;
import com.competitionpartner.modules.matching.dto.EsportsDtos.Mode;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.team.dto.PositionTimeDtos.SyncMode;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.team.mapper.EsportsJobMapper.Rule;
import com.competitionpartner.modules.team.service.PositionTimeValidation;
import com.competitionpartner.modules.user.mapper.SportTimeProfileMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import static com.competitionpartner.modules.matching.domain.RuleMatch.HardState.*;

/** Only consumes a frozen recruitment and the current actor's authorized facts in one read snapshot. */
@Service
public class EsportsMatchingService {
    private final EsportsJobMapper jobs;
    private final EsportsProfileMapper players;
    private final EsportsCatalogMapper catalog;
    private final EsportsPermissionMapper preferences;
    private final SportGoalMatchingService goals;
    private final SportAsyncPreferenceMapper tags;
    private final PositionTimeMapper times;
    private final TeamScheduleMapper schedules;
    private final SportTimeProfileMapper availability;
    private final TeamGameRegionMapper regions;
    public EsportsMatchingService(EsportsJobMapper jobs,EsportsProfileMapper players,EsportsCatalogMapper catalog,
            EsportsPermissionMapper preferences,SportGoalMatchingService goals,SportAsyncPreferenceMapper tags,
            PositionTimeMapper times,TeamScheduleMapper schedules,SportTimeProfileMapper availability,TeamGameRegionMapper regions) {
        this.jobs=jobs;this.players=players;this.catalog=catalog;this.preferences=preferences;
        this.goals=goals;this.tags=tags;this.times=times;this.schedules=schedules;this.availability=availability;this.regions=regions;
    }
    record Factor(HardState state,BigDecimal value) {}
    private static final Factor PENDING=new Factor(UNKNOWN,null);

    @Transactional(propagation=Propagation.MANDATORY)
    public Map<Feature,BigDecimal> evaluate(long actor,long submission,long position,List<HardCheck> checks,
            Set<Field> allowed,Instant now,Instant recruitmentClose,Instant registrationClose,boolean scoring) {
        var values=new EnumMap<Feature,BigDecimal>(Feature.class);
        // 即使用户只打开了段位授权，也必须先通过游戏、平台、区服的核对。
        boolean compatible=checks.stream().allMatch(c->c.state()==PASS);
        var rule=compatible?jobs.submitted(submission,position):null;
        if(rule!=null && !Long.toString(rule.regionId()).equals(regions.submitted(submission).id())) rule=null;
        var rank=rule==null?PENDING:rank(actor,rule,allowed);
        var role=rule==null || rank.state()==FAIL?PENDING:role(actor,rule,allowed,scoring);
        var time=!compatible || rank.state()==FAIL || role.state()==FAIL ? PENDING :
            time(actor,submission,position,allowed,now,recruitmentClose,registrationClose,scoring);
        checks.add(new HardCheck("ESPORT_RANK",rank.state()));
        checks.add(new HardCheck("ESPORT_ROLE",role.state()));
        checks.add(new HardCheck("ESPORT_TIME",time.state()));
        if(!scoring || checks.stream().anyMatch(c->c.state()!=PASS)) return values;

        values.put(Feature.TIME,time.value());
        values.put(Feature.RANK,rank.value());
        values.put(Feature.POSITION,role.value());
        values.put(Feature.GOAL,goals.feature(actor,submission,PASS,allowed.contains(Field.GOAL)));
        if(allowed.contains(Field.COMMUNICATION))
            values.put(Feature.COMMUNICATION,MatchingFeatures.jaccard(
                Set.copyOf(tags.submitted(submission)),Set.copyOf(preferences.preferences(actor))));
        return values;
    }

    private Factor rank(long actor,Rule rule,Set<Field> allowed) {
        if(rule.seasonId()==null || !allowed.contains(Field.RANK)) return PENDING;
        var season=catalog.season(rule.gameId(),rule.seasonId());
        if(season==null || !season.enabled()) return PENDING;
        var user=players.tier(actor,rule.regionId());
        if(user==null || user.seasonId()!=season.id()) return PENDING;
        if(user.tier()<rule.minTier() || user.tier()>rule.maxTier()) return new Factor(FAIL,null);
        var width=catalog.tiers(season.id()).size()-1;
        if(width<1) return PENDING;
        return new Factor(PASS,rule.targetTier()==null?null:MatchingFeatures.distance(
            BigDecimal.valueOf(user.tier()),BigDecimal.valueOf(rule.targetTier()),BigDecimal.valueOf(width)));
    }

    private Factor role(long actor,Rule rule,Set<Field> allowed,boolean scoring) {
        if(rule.roleMode()==Mode.UNKNOWN) return PENDING;
        if(rule.roleMode()==Mode.ANY) return new Factor(PASS,BigDecimal.ONE);
        boolean hard=rule.requiredRole();
        Factor missing=hard?PENDING:new Factor(PASS,null);
        if(!allowed.contains(Field.ROLE) || !hard && !scoring) return missing;
        var required=catalog.role(rule.gameId(),rule.playRoleId());
        if(required==null || !required.enabled()) return missing;
        Mode mode=players.mode(actor,rule.regionId());
        if(mode==Mode.ANY) return new Factor(PASS,BigDecimal.ONE);
        if(mode!=Mode.SELECTED) return missing;
        var choices=players.roles(actor,rule.regionId());
        if(choices.isEmpty() || choices.stream().anyMatch(r->!r.enabled())) return missing;
        boolean contains=choices.stream().anyMatch(r->r.id().equals(rule.playRoleId().toString()));
        return new Factor(!contains && hard?FAIL:PASS,contains?BigDecimal.ONE:BigDecimal.ZERO);
    }

    private Factor time(long actor,long submission,long position,Set<Field> allowed,Instant now,
            Instant recruitmentClose,Instant registrationClose,boolean scoring) {
        try {
            var rule=PositionTimeValidation.normalize(PositionTimeValidation.orUnknown(times.submitted(submission,position)));
            if(rule.syncMode()==SyncMode.NOT_REQUIRED) {
                boolean async=scoring && allowed.contains(Field.TIME) && allowed.contains(Field.COMMUNICATION)
                    && tags.submitted(submission).contains("ASYNC") && preferences.preferences(actor).contains("ASYNC");
                return new Factor(PASS,async?BigDecimal.ONE:null);
            }
            if(rule.syncMode()!=SyncMode.REQUIRED) return PENDING;
            var missing=rule.hardMinimum()?PENDING:new Factor(PASS,null);
            if(!allowed.contains(Field.TIME) || rule.weeklyHours()==null || !scoring && !rule.hardMinimum()) return missing;
            var zone=schedules.submittedZone(submission);
            if(zone==null || availability.zone(actor)==null) return missing;
            var team=new TimeMatch.Schedule(ZoneId.of(zone),schedules.submittedSlots(submission).stream().map(s->
                slot(s.weekday(),s.startMinute(),s.endMinute(),s.validFrom(),s.validTo())).toList());
            var user=new TimeMatch.Schedule(ZoneId.of(availability.zone(actor)),availability.slots(actor).stream().map(s->
                slot(s.weekday(),s.startMinute(),s.endMinute(),s.validFrom(),s.validTo())).toList());
            var result=new CommonTimeCalculator().evaluate(new TimeMatch.Request(now,recruitmentClose,registrationClose,user,team,
                new TimeMatch.Requirement(rule.weeklyHours(),rule.hardMinimum(),true,false,false)));
            return new Factor(rule.hardMinimum()?result.hardState():PASS,result.timeFeature());
        } catch(ApiException | IllegalArgumentException | DateTimeException e) {return PENDING;}
    }
    private static TimeMatch.Slot slot(int day,int from,int to,String first,String last) {
        return new TimeMatch.Slot(day,from,to,first==null?null:LocalDate.parse(first),last==null?null:LocalDate.parse(last));
    }
}
