package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.*;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.MatchingPreparationMapper;
import com.competitionpartner.modules.user.mapper.*;
import com.competitionpartner.modules.team.dto.RecruitmentSubmissionDtos.Skill;
import com.competitionpartner.modules.team.dto.PositionTimeDtos.Rule;
import com.competitionpartner.modules.team.dto.PositionTimeDtos.SyncMode;
import com.competitionpartner.modules.team.mapper.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Authorized internal calculation. This class never publishes explanations or profile values. */
@Service
public class AuthorizedMatchingFeatures {
    private final MatchingPreparationMapper facts;
    private final MatchingConsentMapper consents;
    private final MatchingProfileMapper profiles;
    private final TeamMatchingTagsMapper tags;
    private final TeamScheduleMapper schedules;
    public AuthorizedMatchingFeatures(MatchingPreparationMapper facts,MatchingConsentMapper consents,
            MatchingProfileMapper profiles,TeamMatchingTagsMapper tags,TeamScheduleMapper schedules) {
        this.facts=facts;this.consents=consents;this.profiles=profiles;this.tags=tags;this.schedules=schedules;
    }
    public record Features(Map<Feature,BigDecimal> values,List<HardCheck> checks,TimeMatch.Result time,
            long profileVersion,long consentVersion,List<PreparedMatch.MemberVersion> members,Set<Feature> displayable) {}

    @Transactional(propagation=Propagation.MANDATORY)
    public Features read(long actor,long team,long submission,List<Skill> needs,Rule timeRule,
            Instant now,Instant recruitmentDeadline,Instant registrationDeadline) {
        return read(actor,team,submission,needs,timeRule,now,recruitmentDeadline,registrationDeadline,null);
    }
    public Features readForRecommendation(long actor,long team,long submission,List<Skill> needs,Rule timeRule,Instant now,Instant recruitmentDeadline,Instant registrationDeadline,RecommendationPermissions.Policy policy){
        return read(actor,team,submission,needs,timeRule,now,recruitmentDeadline,registrationDeadline,policy);
    }
    private Features read(long actor,long team,long submission,List<Skill> needs,Rule timeRule,Instant now,Instant recruitmentDeadline,Instant registrationDeadline,RecommendationPermissions.Policy policy){
        var consent=consents.read(actor);
        if(consent!=null && policy!=null && policy.external())consent=new MatchingConsentMapper.Stored(consent.version(),consent.useSkills()&&policy.allows("SKILL"),consent.useCommonTime()&&policy.allows("TIME"),consent.useGoals()&&policy.allows("GOAL"),consent.usePreferences()&&policy.allows("PREFERENCE"),consent.displaySkills(),consent.displayCommonTime(),consent.displayGoals(),consent.displayPreferences());
        var values=new EnumMap<Feature,BigDecimal>(Feature.class);
        var checks=new ArrayList<HardCheck>();
        var members=new ArrayList<PreparedMatch.MemberVersion>();
        var display=EnumSet.noneOf(Feature.class);
        boolean hasHardSkills=needs.stream().anyMatch(Skill::hardRequired);
        Map<String,Integer> hardSkills=consent!=null && consent.useSkills() && hasHardSkills?levels(actor):Map.of();
        HardState skillState=HardState.PASS;
        for(var need:needs) if(need.hardRequired()) {
            var level=hardSkills.get(need.skillId());
            if(level==null) {if(skillState!=HardState.FAIL)skillState=HardState.UNKNOWN;}
            else if(level<need.requiredLevel())skillState=HardState.FAIL;
        }
        checks.add(new HardCheck("HARD_SKILLS",skillState));
        if(skillState==HardState.FAIL) {
            // The candidate's authorized hard facts already exclude this position.
            // No member coverage, goals, preferences or schedule are needed.
            checks.add(new HardCheck("COMMON_TIME_MINIMUM",timeRule.hardMinimum()?HardState.UNKNOWN:HardState.PASS));
            checks.add(new HardCheck("OFFICIAL_ELIGIBILITY",HardState.UNKNOWN));
            return new Features(Map.of(),List.copyOf(checks),null,0,consent==null?0:consent.version(),List.of(),Set.of());
        }
        TimeMatch.Result time=null;
        if(timeRule.hardMinimum() && consent!=null && consent.useCommonTime()) {
            // Validated hard minima require synchronous time; async preferences are not needed here.
            time=commonTime(actor,submission,timeRule,now,recruitmentDeadline,registrationDeadline,false,false);
            if(time.hardState()==HardState.FAIL) {
                checks.add(new HardCheck("COMMON_TIME_MINIMUM",HardState.FAIL));
                checks.add(new HardCheck("OFFICIAL_ELIGIBILITY",HardState.UNKNOWN));
                return new Features(Map.of(),List.copyOf(checks),time,0,consent.version(),List.of(),Set.of());
            }
        }
        if(consent!=null && consent.useSkills() && !needs.isEmpty()) {
            var candidate=hasHardSkills?hardSkills:levels(actor);
            var coverage=new HashMap<String,Integer>();boolean known=true,mayDisplay=policy!=null && !policy.external() || consent.displaySkills();
            var active=facts.members(team);
            for(var member:active) {
                var grant=consents.read(member.userId());
                members.add(new PreparedMatch.MemberVersion(member.membershipId(),version(facts.profileVersion(member.userId())),grant==null?0:grant.version()));
                if(!"ACTIVE".equals(member.status()) || !"ADULT".equals(member.ageBand()) || grant==null || !grant.useSkills() || (policy!=null && member.userId()!=policy.viewer() && !grant.displaySkills())) {
                    known=false;mayDisplay=false;continue;
                }
                var skills=levels(member.userId());mayDisplay&=policy!=null && member.userId()==policy.viewer() || grant.displaySkills();
                for(var need:needs) {
                    var level=skills.get(need.skillId());
                    if(level==null)known=false;else coverage.merge(need.skillId(),level,Math::max);
                }
            }
            if(active.isEmpty())known=false;
            values.put(Feature.SKILL,known?MatchingFeatures.skillGain(needs.stream()
                .map(n->new MatchingFeatures.SkillNeed(n.skillId(),n.requiredLevel(),n.importance())).toList(),coverage,candidate):null);
            if(mayDisplay && known)display.add(Feature.SKILL);
        }
        if(consent!=null && consent.useGoals()) {
            values.put(Feature.GOAL,MatchingFeatures.jaccard(new HashSet<>(profiles.tags(actor,"GOAL")),new HashSet<>(tags.submitted(submission,"GOAL"))));
            if(consent.displayGoals())display.add(Feature.GOAL);
        }
        Set<String> preferences=consent!=null && consent.usePreferences()?new HashSet<>(profiles.tags(actor,"COOPERATION")):Set.of();
        var teamPreferences=new HashSet<>(tags.submitted(submission,"COOPERATION"));
        if(consent!=null && consent.usePreferences()) {
            values.put(Feature.PREFERENCE,MatchingFeatures.jaccard(preferences,teamPreferences));
            if(consent.displayPreferences())display.add(Feature.PREFERENCE);
        }
        if(consent!=null && consent.useCommonTime()) {
            if(time==null)time=commonTime(actor,submission,timeRule,now,recruitmentDeadline,registrationDeadline,
                preferences.contains("ASYNC"),teamPreferences.contains("ASYNC"));
            values.put(Feature.TIME,time.timeFeature());
            if(consent.displayCommonTime())display.add(Feature.TIME);
        }
        checks.add(new HardCheck("COMMON_TIME_MINIMUM",timeRule.hardMinimum()?(time==null?HardState.UNKNOWN:time.hardState()):HardState.PASS));
        // Structured official eligibility still remains unmodeled.
        checks.add(new HardCheck("OFFICIAL_ELIGIBILITY",HardState.UNKNOWN));
        return new Features(Collections.unmodifiableMap(values),List.copyOf(checks),time,version(facts.profileVersion(actor)),
            consent==null?0:consent.version(),List.copyOf(members),Set.copyOf(display));
    }
    private TimeMatch.Result commonTime(long actor,long submission,Rule rule,Instant now,
            Instant recruitmentDeadline,Instant registrationDeadline,boolean acceptsAsync,boolean teamAcceptsAsync) {
        TimeMatch.Schedule personal=null,expected=null;
        if(rule.syncMode()==SyncMode.REQUIRED && rule.weeklyHours()!=null) {
            var root=profiles.root(actor);
            if(root!=null && root.timeZone()!=null)personal=new TimeMatch.Schedule(ZoneId.of(root.timeZone()),profiles.availability(actor).stream()
                .map(s->new TimeMatch.Slot(s.weekday(),s.startMinute(),s.endMinute(),date(s.validFrom()),date(s.validTo()))).toList());
            var zone=schedules.submittedZone(submission);
            if(zone!=null)expected=new TimeMatch.Schedule(ZoneId.of(zone),schedules.submittedSlots(submission).stream()
                .map(s->new TimeMatch.Slot(s.weekday(),s.startMinute(),s.endMinute(),date(s.validFrom()),date(s.validTo()))).toList());
        }
        Boolean synchronous=switch(rule.syncMode()){case REQUIRED->true;case NOT_REQUIRED->false;case UNKNOWN->null;};
        return new CommonTimeCalculator().evaluate(new TimeMatch.Request(now,recruitmentDeadline,registrationDeadline,personal,expected,
            new TimeMatch.Requirement(rule.weeklyHours(),rule.hardMinimum(),synchronous,acceptsAsync,teamAcceptsAsync)));
    }
    private Map<String,Integer> levels(long actor) {
        var result=new HashMap<String,Integer>();for(var s:facts.levels(actor))result.put(s.id(),s.level());return result;
    }
    private static long version(Long version){return version==null?0:version;}
    private static LocalDate date(String value){return value==null?null:LocalDate.parse(value);}
}
