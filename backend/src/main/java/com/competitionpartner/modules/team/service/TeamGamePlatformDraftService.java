package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.dto.TeamGamePlatformDtos.*;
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
public class TeamGamePlatformDraftService {
    private static final String OPERATION="TEAM_GAME_PLATFORM_DRAFT_SAVE";
    private final TeamService access;
    private final TeamMapper teams;
    private final RecruitmentMapper drafts;
    private final TeamGamePlatformMapper platforms;
    private final TeamCompetitionAccess competitions;
    private final NotificationService notifications;
    private final Clock clock;
    private final TeamGamePlatformRules platformRules;
    private final TeamGameRegionMapper regions;
    private final ObjectMapper json=new ObjectMapper();
    public TeamGamePlatformDraftService(TeamService access,TeamMapper teams,RecruitmentMapper drafts,TeamGamePlatformMapper platforms,
            TeamCompetitionAccess competitions,NotificationService notifications,Clock clock,TeamGamePlatformRules platformRules,TeamGameRegionMapper regions) {
        this.regions=regions;this.platformRules=platformRules;this.access=access;this.teams=teams;this.drafts=drafts;this.platforms=platforms;this.competitions=competitions;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Draft read(long actor,long team) {
        var owned=access.detail(actor,team);
        return new Draft(owned.id(),owned.version(),owned.reviewStatus(),owned.lifecycle(),platformRules.draft(team));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public TeamDtos.Receipt save(long actor,long team,String key,Update input) {
        var known=access.detail(actor,team);
        competitions.lock(Long.parseLong(known.scopeId()));
        if(teams.lockUser(actor)==null)throw missing();
        var locked=teams.lock(actor,team);if(locked==null)throw missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供合法操作标识");
        var body=normalize(input);
        String hash=hash(body);var previous=teams.replay(actor,OPERATION,team,key);
        if(previous!=null) {
            if(!hash.equals(previous.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同键不能用于不同电竞平台");
            return json.readValue(previous.responseJson,TeamDtos.Receipt.class);
        }
        var current=access.detail(actor,team);
        if(!"ACTIVE".equals(locked.lifecycle) || !"DRAFT".equals(current.reviewStatus()) || locked.version==Long.MAX_VALUE || locked.version!=body.expectedVersion()
            || current.memberCount()<1 || current.memberCount()>current.capacity())throw changed();
        var now=clock.instant();var rules=competitions.requireCreation(locked.scopeId,locked.sourceRevisionId(),now);
        if(current.capacity()<rules.minimum() || current.capacity()>rules.maximum() || !current.recruitmentDeadline().isAfter(now) || current.recruitmentDeadline().isAfter(rules.closesAt()))throw changed();
        Long requested=body.mode()==Mode.SELECTED?Long.parseLong(body.platformId()):null;
        Long parent=requested==null?null:platformRules.require(team,requested,rules.categoryCode());
        if(!java.util.Objects.equals(platforms.selected(team),requested) && regions.selected(team)!=null)throw new ApiException(HttpStatus.CONFLICT,"TEAM_GAME_REGION_CLEAR_REQUIRED","请先明确清空团队区服要求，再修改平台");
        if(!java.util.Objects.equals(platforms.selected(team),requested)){
            platforms.clear(team);if(requested!=null)platforms.put(team,parent,requested);
        }
        if(drafts.version(team,locked.version)!=1)throw changed();
        drafts.event(team,locked.version+1,actor);
        notifications.publishTeamDraft(actor,locked.scopeId,locked.sourceRevisionId(),team,locked.version+1);
        var receipt=new TeamDtos.Receipt(Long.toString(team),locked.version+1,"ACTIVE");
        teams.remember(actor,OPERATION,team,key,hash,json.writeValueAsString(receipt));return receipt;
    }
    private static Update normalize(Update input){if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.mode()==null || (input.mode()==Mode.UNKNOWN?input.platformId()!=null:input.platformId()==null))throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_GAME_PLATFORM_INVALID","请选择未填写或指定电竞平台");if(input.platformId()!=null){try{if(!input.platformId().matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();Long.parseLong(input.platformId());}catch(NumberFormatException e){throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_GAME_PLATFORM_INVALID","电竞平台编号无效");}}return input;}
    private String hash(Update body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"TEAM_GAME_PLATFORM_DRAFT_CHANGED","团队、来源或草稿版本已变化，请重新读取");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问团队");}
}
