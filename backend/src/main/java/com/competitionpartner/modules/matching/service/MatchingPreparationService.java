package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.matching.domain.*;
import com.competitionpartner.modules.matching.dto.EsportsDtos.Field;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.MatchingPreparationMapper;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.team.service.PositionTimeValidation;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.temporal.ChronoUnit;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Internal user-to-one-position adapter. No Controller, public projection, ranking or write side effects. */
@Service
public class MatchingPreparationService {
    private final MatchingPreparationMapper facts;
    private final PublicRecruitmentMapper recruitments;
    private final RecruitmentSubmissionMapper snapshots;
    private final PositionTimeMapper times;
    private final TeamCompetitionAccess competitions;
    private final UserBlockMapper blocks;
    private final AuthorizedMatchingFeatures features;
    private final Clock clock;
    private final CooperationMatchingService cooperation;
    private final LocationMatchingService location;
    private final ExperienceMatchingService experience;
    private final SportHardFilter sports;
    private final SportVenueMatchingService sportVenue;
    private final SportPositionMatchingService sportPosition;
    private final SportTimeMatchingService sportTime;
    private final SportLevelMatchingService sportLevel;
    private final SportGoalMatchingService sportGoal;
    private final EsportsPermissionService esportsPermissions;
    private final EsportsMatchingService esports;
    private final GameMatchingService games;
    private final GamePlatformMatchingService gamePlatforms;
    private final GameRegionMatchingService gameRegions;
    public MatchingPreparationService(MatchingPreparationMapper facts,PublicRecruitmentMapper recruitments,
            RecruitmentSubmissionMapper snapshots,PositionTimeMapper times,TeamCompetitionAccess competitions,
            UserBlockMapper blocks,AuthorizedMatchingFeatures features,Clock clock,CooperationMatchingService cooperation,LocationMatchingService location,
            ExperienceMatchingService experience,SportHardFilter sports,SportVenueMatchingService sportVenue,SportPositionMatchingService sportPosition,SportTimeMatchingService sportTime,SportLevelMatchingService sportLevel,SportGoalMatchingService sportGoal,GameMatchingService games,GamePlatformMatchingService gamePlatforms,GameRegionMatchingService gameRegions,
            EsportsPermissionService esportsPermissions,EsportsMatchingService esports) {
        this.esportsPermissions=esportsPermissions;this.esports=esports;
        this.gameRegions=gameRegions;
        this.gamePlatforms=gamePlatforms;
        this.games=games;
        this.sports=sports;
        this.sportVenue=sportVenue;
        this.sportPosition=sportPosition;
        this.sportTime=sportTime;
        this.sportLevel=sportLevel;
        this.sportGoal=sportGoal;
        this.facts=facts;this.recruitments=recruitments;this.snapshots=snapshots;this.times=times;
        this.location=location;this.cooperation=cooperation;this.competitions=competitions;this.blocks=blocks;this.features=features;this.clock=clock;
        this.experience=experience;
    }
    /** Future HTTP callers must get actor from the current server session, never a request userId. */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Optional<PreparedMatch> prepare(long actor,long team,long expectedSubmission,String positionCode) {
        return prepare(actor,team,expectedSubmission,positionCode,true,null,null,null);
    }
    /** Current HTTP previews need sport hard checks only, with the same authorization and read snapshot. */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Optional<PreparedMatch> prepareForPreview(long actor,long team,long expectedSubmission,String positionCode) {
        return prepare(actor,team,expectedSubmission,positionCode,false,null,null,null);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Optional<PreparedMatch> prepareForRecommendation(long actor,long team,long expectedSubmission,String code,RecommendationPermissions.Policy policy,java.time.Instant evaluatedAt,java.time.Instant visibilityAt){
        return prepare(actor,team,expectedSubmission,code,true,java.util.Objects.requireNonNull(policy),evaluatedAt,visibilityAt);
    }
    private HardCheck sportProjectForRecommendation(long actor,long submission,RecommendationPermissions.Policy policy){return sports.recommendationProject(actor,submission,policy.allows("PROJECT"));}
    private Optional<PreparedMatch> prepare(long actor,long team,long expectedSubmission,String positionCode,boolean includeSportFeatures,RecommendationPermissions.Policy policy,java.time.Instant evaluatedAt,java.time.Instant visibilityAt) {
        if(actor<=0 || team<=0 || expectedSubmission<=0 || positionCode==null || !positionCode.matches("[A-Za-z0-9_-]{1,40}"))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请明确用户上下文、招募版本与岗位");
        var account=facts.account(actor);
        if(account==null || !"ACTIVE".equals(account.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(!"ADULT".equals(account.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前匹配使用仅面向成年人");
        var now=visibilityAt==null?clock.instant().truncatedTo(ChronoUnit.MICROS):visibilityAt;
        var evaluation=evaluatedAt==null?now:evaluatedAt;
        var scope=recruitments.scope(team);if(scope==null)return Optional.empty();
        var rules=competitions.publicRecruitmentRules(scope,now);if(rules==null)return Optional.empty();
        var recruitment=recruitments.detail(team,scope,rules,now);
        if(recruitment==null || recruitment.submissionId!=expectedSubmission)return Optional.empty();
        var state=facts.team(team);
        if(state==null || state.captainId()==actor || facts.occupied(actor,scope)!=0 || blocks.between(actor,state.captainId())!=0)return Optional.empty();
        var position=snapshots.positions(expectedSubmission).stream().filter(p->p.code().equals(positionCode)).findFirst().orElse(null);
        if(position==null || facts.livePosition(team,position.positionId())!=1 || facts.positionMembers(team,position.positionId())>=position.targetCount())return Optional.empty();
        var domain=Domain.valueOf(rules.categoryCode());
        boolean supported=EnumSet.of(Domain.ACADEMIC,Domain.TECHNOLOGY,Domain.ENTREPRENEURSHIP,Domain.ARTS).contains(domain);
        var checks=List.of(new HardCheck("CURRENT_RECRUITMENT",HardState.PASS));
        if(domain==Domain.SPORTS && policy!=null){
            var all=new ArrayList<HardCheck>(checks);
            var project=sportProjectForRecommendation(actor,expectedSubmission,policy);all.add(project);
            java.util.function.BooleanSupplier excluded=()->all.stream().anyMatch(h->h.state()==HardState.FAIL);
            all.add(excluded.getAsBoolean()?new HardCheck("SPORT_VENUE",HardState.UNKNOWN):sportVenue.check(actor,expectedSubmission,project.state(),policy.allows("VENUE")));
            all.add(excluded.getAsBoolean()?new HardCheck("SPORT_POSITION",HardState.UNKNOWN):sportPosition.recommendationCheck(actor,expectedSubmission,position.positionId(),project.state(),policy.allows("SPORT_POSITION")));
            all.add(excluded.getAsBoolean()?new HardCheck("SPORT_LEVEL",HardState.UNKNOWN):sportLevel.recommendationCheck(actor,expectedSubmission,position.positionId(),project.state(),policy.allows("SPORT_LEVEL")));
            all.add(excluded.getAsBoolean()?new HardCheck("SPORT_TIME",HardState.UNKNOWN):sportTime.recommendationCheck(actor,expectedSubmission,position.positionId(),project.state(),evaluation,recruitment.recruitmentDeadline,rules.closesAt(),policy.allows("SPORT_TIME")));
            all.add(new HardCheck("OFFICIAL_ELIGIBILITY",HardState.UNKNOWN));
            var values=new EnumMap<Feature,BigDecimal>(Feature.class);
            if(!excluded.getAsBoolean() && project.state()==HardState.PASS){
                values.put(Feature.VENUE,sportVenue.coverage(actor,expectedSubmission,project.state(),policy.allows("VENUE")));
                values.put(Feature.POSITION,sportPosition.recommendationFeature(actor,expectedSubmission,position.positionId(),project.state(),policy.allows("SPORT_POSITION")));
                values.put(Feature.LEVEL,sportLevel.recommendationFeature(actor,expectedSubmission,position.positionId(),project.state(),policy.allows("SPORT_LEVEL")));
                values.put(Feature.TIME,sportTime.recommendationFeature(actor,expectedSubmission,position.positionId(),project.state(),evaluation,recruitment.recruitmentDeadline,rules.closesAt(),policy.allows("SPORT_TIME"),policy.allows("PREFERENCE")));
                values.put(Feature.GOAL,sportGoal.feature(actor,expectedSubmission,project.state(),policy.allows("GOAL")));
            }
            return Optional.of(new PreparedMatch(team,expectedSubmission,position.positionId(),rules.revision(),state.version(),0,0,evaluation,new RuleMatchingEngine().evaluate(new Input(domain,true,all,values)),null,List.of(),Set.of()));
        }
        if(domain==Domain.SPORTS){
            var sportsChecks=new ArrayList<>(checks);
            sportsChecks.addAll(sports.check(actor,expectedSubmission,position.positionId(),now,recruitment.recruitmentDeadline,rules.closesAt()));
            var values=new EnumMap<Feature,BigDecimal>(Feature.class);
            // Unknown official eligibility still suppresses totals; known hard failures suppress feature reads.
            boolean excluded=sportsChecks.stream().anyMatch(c->c.state()==HardState.FAIL);
            boolean projectPassed=sportsChecks.stream().anyMatch(c->c.code().equals("SPORT_PROJECT") && c.state()==HardState.PASS);
            boolean venuePassed=sportsChecks.stream().anyMatch(c->c.code().equals("SPORT_VENUE") && c.state()==HardState.PASS);
            if(includeSportFeatures && !excluded && projectPassed && venuePassed)
                values.put(Feature.VENUE,sportVenue.coverage(actor,expectedSubmission,HardState.PASS));
            if(includeSportFeatures && !excluded && projectPassed)
                values.put(Feature.POSITION,sportPosition.compatibility(actor,expectedSubmission,position.positionId(),HardState.PASS));
            if(includeSportFeatures && !excluded && projectPassed)
                values.put(Feature.TIME,sportTime.feature(actor,expectedSubmission,position.positionId(),HardState.PASS,now,recruitment.recruitmentDeadline,rules.closesAt()));
            if(includeSportFeatures && !excluded && projectPassed)
                values.put(Feature.LEVEL,sportLevel.feature(actor,expectedSubmission,position.positionId(),HardState.PASS));
            if(includeSportFeatures && !excluded && projectPassed)
                values.put(Feature.GOAL,sportGoal.feature(actor,expectedSubmission,HardState.PASS));
            return Optional.of(new PreparedMatch(team,expectedSubmission,position.positionId(),rules.revision(),state.version(),0,0,now,
                new RuleMatchingEngine().evaluate(new Input(domain,true,sportsChecks,values)),null,List.of(),Set.of()));
        }
        if(domain==Domain.ESPORTS) {
            var gameChecks=new ArrayList<>(checks);
            var allowed=esportsPermissions.allowed(actor,policy!=null && policy.external());
            // 原有本人单项核对保持原权限。用于推荐时，还须明确选择该新用途。
            var gameCheck=policy==null || allowed.contains(Field.GAME)?games.check(actor,expectedSubmission):
                new HardCheck("ESPORT_GAME",HardState.UNKNOWN);
            gameChecks.add(gameCheck);
            var platformCheck=policy==null || allowed.contains(Field.PLATFORM)?gamePlatforms.check(actor,expectedSubmission,gameCheck.state()):
                new HardCheck("ESPORT_PLATFORM",HardState.UNKNOWN);
            gameChecks.add(platformCheck);
            gameChecks.add(policy==null || allowed.contains(Field.REGION)?
                gameRegions.check(actor,expectedSubmission,gameCheck.state(),platformCheck.state()):
                new HardCheck("ESPORT_REGION",HardState.UNKNOWN));
            var values=esports.evaluate(actor,expectedSubmission,position.positionId(),gameChecks,allowed,
                evaluation,recruitment.recruitmentDeadline,rules.closesAt(),policy!=null);
            gameChecks.add(new HardCheck("OFFICIAL_ELIGIBILITY",HardState.UNKNOWN));
            return Optional.of(new PreparedMatch(team,expectedSubmission,position.positionId(),rules.revision(),state.version(),0,0,evaluation,
                new RuleMatchingEngine().evaluate(new Input(domain,true,gameChecks,values)),null,List.of(),Set.of()));
        }
        if(!supported) return Optional.of(new PreparedMatch(team,expectedSubmission,position.positionId(),rules.revision(),state.version(),0,0,now,
            new RuleMatchingEngine().evaluate(new Input(domain,false,checks,Map.of())),null,List.of(),Set.of()));
        try {
            var cooperationCheck=policy==null?cooperation.check(actor,expectedSubmission,position.positionId()):cooperation.check(actor,expectedSubmission,position.positionId(),policy.allows("COOPERATION"));
            var locationCheck=policy==null?location.check(actor,expectedSubmission,position.positionId()):location.check(actor,expectedSubmission,position.positionId(),policy.allows("LOCATION"));
            if(cooperationCheck.state()==HardState.FAIL || locationCheck.state()==HardState.FAIL) {
                // Unread conditions stay unknown. A known exclusion needs no soft profile or member data.
                var excludedChecks=List.of(checks.get(0),new HardCheck("HARD_SKILLS",HardState.UNKNOWN),
                    new HardCheck("COMMON_TIME_MINIMUM",HardState.UNKNOWN),new HardCheck("OFFICIAL_ELIGIBILITY",HardState.UNKNOWN),
                    cooperationCheck,locationCheck);
                return Optional.of(new PreparedMatch(team,expectedSubmission,position.positionId(),rules.revision(),state.version(),0,0,now,
                    new RuleMatchingEngine().evaluate(new Input(domain,true,excludedChecks,Map.of())),null,List.of(),Set.of()));
            }
            var assembled=policy==null?features.read(actor,team,expectedSubmission,snapshots.skills(expectedSubmission,position.positionId()),
                PositionTimeValidation.orUnknown(times.submitted(expectedSubmission,position.positionId())),now,recruitment.recruitmentDeadline,rules.closesAt()):
                features.readForRecommendation(actor,team,expectedSubmission,snapshots.skills(expectedSubmission,position.positionId()),PositionTimeValidation.orUnknown(times.submitted(expectedSubmission,position.positionId())),evaluation,recruitment.recruitmentDeadline,rules.closesAt(),policy);
            var all=new ArrayList<>(checks);all.addAll(assembled.checks());all.add(cooperationCheck);
            all.add(locationCheck);
            var values=new EnumMap<Feature,BigDecimal>(Feature.class);
            values.putAll(assembled.values());
            boolean excluded=all.stream().anyMatch(check->check.state()==HardState.FAIL);
            values.put(Feature.LOCATION,excluded?null:(policy==null?cooperation.onlineLocation(actor,expectedSubmission,position.positionId(),domain):(cooperationCheck.state()==HardState.PASS && locationCheck.state()==HardState.PASS?BigDecimal.ONE:null)));
            values.put(Feature.EXPERIENCE,excluded?null:(policy==null?experience.read(actor,expectedSubmission,position.positionId(),domain):experience.read(actor,expectedSubmission,position.positionId(),domain,policy.allows("EXPERIENCE"))));
            return Optional.of(new PreparedMatch(team,expectedSubmission,position.positionId(),rules.revision(),state.version(),
                assembled.profileVersion(),assembled.consentVersion(),evaluation,new RuleMatchingEngine().evaluate(new Input(domain,true,all,values)),
                assembled.time(),assembled.members(),assembled.displayable()));
        } catch(IllegalArgumentException | DateTimeException cause) {
            throw new ApiException(HttpStatus.CONFLICT,"MATCH_DATA_INCONSISTENT","已存匹配资料无法一致解释，请重新核对");
        }
    }
}
