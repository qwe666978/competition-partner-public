package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.EsportsDtos;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.dto.TeamGameRegionDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class TeamGameRegionDraftService {
    private static final String OPERATION="TEAM_GAME_REGION_DRAFT_SAVE";
    private final TeamService access;
    private final TeamMapper teams;
    private final RecruitmentMapper drafts;
    private final TeamGameRegionMapper regions;
    private final TeamCompetitionAccess competitions;
    private final NotificationService notifications;
    private final Clock clock;
    private final TeamGameRegionRules regionRules;
    private final EsportsJobMapper jobs;
    private final EsportsJobRules jobRules;
    private final TeamGameMapper games;
    private final ObjectMapper json=new ObjectMapper();
    public TeamGameRegionDraftService(TeamService access,TeamMapper teams,RecruitmentMapper drafts,TeamGameRegionMapper regions,
            TeamCompetitionAccess competitions,NotificationService notifications,Clock clock,TeamGameRegionRules regionRules,
            TeamGameMapper games,EsportsJobMapper jobs,EsportsJobRules jobRules) {
        this.games=games;this.jobs=jobs;this.jobRules=jobRules;
        this.regionRules=regionRules;this.access=access;this.teams=teams;this.drafts=drafts;this.regions=regions;this.competitions=competitions;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Draft read(long actor,long team) {
        var owned=access.detail(actor,team);
        return new Draft(owned.id(),owned.version(),owned.reviewStatus(),owned.lifecycle(),regionRules.draft(team));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public TeamDtos.Receipt save(long actor,long team,String key,Update input) {
        var body=normalize(input);
        return mutate(actor,team,key,OPERATION,body.expectedVersion(),body,category->{
            Long requested=body.mode()==Mode.SELECTED?Long.parseLong(body.regionId()):null;
            Long parent=requested==null?null:regionRules.require(team,requested,category);
            if(!java.util.Objects.equals(regions.selected(team),requested)){
                if(!jobs.configured(team,true).isEmpty()) throw new ApiException(HttpStatus.CONFLICT,
                    "TEAM_ESPORTS_CLEAR_FIRST","请先清空所有在用或暂时停用岗位的位置与段位要求，再修改区服");
                regions.clear(team);if(requested!=null)regions.put(team,parent,requested);
            }
        });
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public EsportsDtos.Draft jobDraft(long actor,long team) {
        var owned=access.detail(actor,team);
        if(!"ESPORTS".equals(owned.categoryCode())) throw EsportsDtos.unavailable();
        var region=regions.draft(team);
        var game=games.selected(team);
        var positions=new java.util.ArrayList<>(drafts.positions(team));
        for(var omitted:drafts.omittedPositions(team)) if(jobs.draft(omitted.id())!=null) positions.add(omitted);
        return new EsportsDtos.Draft(owned.id(),owned.version(),owned.reviewStatus(),owned.lifecycle(),
            game==null?null:game.toString(),region==null?null:region.name(),region!=null && region.enabled(),
            positions.stream().map(p->new EsportsDtos.Job(p.code(),p.title(),jobRules.describe(jobs.draft(p.id())))).toList());
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public TeamDtos.Receipt saveJob(long actor,long team,String key,String code,EsportsDtos.RequirementInput input) {
        if(!code.matches("[A-Za-z0-9_-]{1,40}")) throw EsportsDtos.invalid();
        return mutate(actor,team,key,"TEAM_ESPORTS_JOB",input.expectedVersion(),java.util.List.of(code,input),category->{
            if(!"ESPORTS".equals(category)) throw EsportsDtos.invalid();
            var position=drafts.positions(team).stream().filter(p->code.equals(p.code())).findFirst();
            boolean clearing=input.roleMode()==EsportsDtos.Mode.UNKNOWN && input.seasonId()==null;
            if(position.isEmpty() && clearing) position=drafts.omittedPositions(team).stream().filter(p->code.equals(p.code())).findFirst();
            long positionId=position.orElseThrow(EsportsDtos::unavailable).id();
            var game=games.selected(team);
            var region=regions.selected(team);
            var rule=EsportsJobRules.normalize(game==null?0:game,region==null?0:region,input);
            if(!clearing){
                if(game==null || region==null) throw EsportsDtos.stale();
                regionRules.require(team,region,category);
                if(!jobRules.valid(rule,game,region)) throw EsportsDtos.stale();
            }
            jobs.clear(team,positionId);
            if(!clearing) jobs.insert(team,positionId,rule);
        });
    }

    /** 两类草稿共用队长校验、锁顺序、版本与成功回执，不接受前端指定操作者。 */
    private TeamDtos.Receipt mutate(long actor,long team,String key,String operation,long version,Object body,
                                   java.util.function.Consumer<String> mutation) {
        var known=access.detail(actor,team);
        competitions.lock(Long.parseLong(known.scopeId()));
        if(teams.lockUser(actor)==null)throw missing();
        var locked=teams.lock(actor,team);if(locked==null)throw missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供合法操作标识");
        String hash=hash(body);var previous=teams.replay(actor,operation,team,key);
        if(previous!=null) {
            if(!hash.equals(previous.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同一操作键不能用于不同电竞要求");
            return json.readValue(previous.responseJson,TeamDtos.Receipt.class);
        }
        var current=access.detail(actor,team);
        if(!"ACTIVE".equals(locked.lifecycle) || !"DRAFT".equals(current.reviewStatus()) || locked.version==Long.MAX_VALUE || locked.version!=version
            || current.memberCount()<1 || current.memberCount()>current.capacity())throw changed();
        var now=clock.instant();var rules=competitions.requireCreation(locked.scopeId,locked.sourceRevisionId(),now);
        if(current.capacity()<rules.minimum() || current.capacity()>rules.maximum() || !current.recruitmentDeadline().isAfter(now) || current.recruitmentDeadline().isAfter(rules.closesAt()))throw changed();
        mutation.accept(rules.categoryCode());
        if(drafts.version(team,locked.version)!=1)throw changed();
        drafts.event(team,locked.version+1,actor);
        notifications.publishTeamDraft(actor,locked.scopeId,locked.sourceRevisionId(),team,locked.version+1);
        var receipt=new TeamDtos.Receipt(Long.toString(team),locked.version+1,"ACTIVE");
        teams.remember(actor,operation,team,key,hash,json.writeValueAsString(receipt));return receipt;
    }
    private static Update normalize(Update input){if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.mode()==null || (input.mode()==Mode.UNKNOWN?input.regionId()!=null:input.regionId()==null))throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_GAME_REGION_INVALID","请选择未填写或指定电竞区服");if(input.regionId()!=null){try{if(!input.regionId().matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();Long.parseLong(input.regionId());}catch(NumberFormatException e){throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_GAME_REGION_INVALID","电竞区服编号无效");}}return input;}
    private String hash(Object body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"TEAM_GAME_REGION_DRAFT_CHANGED","团队、来源或草稿版本已变化，请重新读取");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问团队");}
}
