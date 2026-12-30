package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.dto.TeamSportDtos.*;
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
public class TeamSportDraftService {
    private static final String OPERATION="TEAM_SPORT_DRAFT_SAVE";
    private final TeamService access;
    private final TeamMapper teams;
    private final RecruitmentMapper drafts;
    private final TeamSportMapper sports;
    private final TeamCompetitionAccess competitions;
    private final NotificationService notifications;
    private final Clock clock;
    private final TeamSportRules sportRules;
    private final ObjectMapper json=new ObjectMapper();
    public TeamSportDraftService(TeamService access,TeamMapper teams,RecruitmentMapper drafts,TeamSportMapper sports,
            TeamCompetitionAccess competitions,NotificationService notifications,Clock clock,TeamSportRules sportRules) {
        this.sportRules=sportRules;this.access=access;this.teams=teams;this.drafts=drafts;this.sports=sports;this.competitions=competitions;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Draft read(long actor,long team) {
        var owned=access.detail(actor,team);
        return new Draft(owned.id(),owned.version(),owned.reviewStatus(),owned.lifecycle(),sportRules.draft(team));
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
            if(!hash.equals(previous.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同键不能用于不同运动项目");
            return json.readValue(previous.responseJson,TeamDtos.Receipt.class);
        }
        var current=access.detail(actor,team);
        if(!"ACTIVE".equals(locked.lifecycle) || !"DRAFT".equals(current.reviewStatus()) || locked.version==Long.MAX_VALUE || locked.version!=body.expectedVersion()
            || current.memberCount()<1 || current.memberCount()>current.capacity())throw changed();
        var now=clock.instant();var rules=competitions.requireCreation(locked.scopeId,locked.sourceRevisionId(),now);
        if(current.capacity()<rules.minimum() || current.capacity()>rules.maximum() || !current.recruitmentDeadline().isAfter(now) || current.recruitmentDeadline().isAfter(rules.closesAt()))throw changed();
        Long requested=body.mode()==Mode.SELECTED?Long.parseLong(body.sportId()):null;
        sportRules.requireProjectChange(team,requested);
        if(requested!=null)sportRules.require(requested,rules.categoryCode());
        if(!java.util.Objects.equals(sports.selected(team),requested)){
            sports.clear(team);if(requested!=null)sports.put(team,requested);
        }
        if(drafts.version(team,locked.version)!=1)throw changed();
        drafts.event(team,locked.version+1,actor);
        notifications.publishTeamDraft(actor,locked.scopeId,locked.sourceRevisionId(),team,locked.version+1);
        var receipt=new TeamDtos.Receipt(Long.toString(team),locked.version+1,"ACTIVE");
        teams.remember(actor,OPERATION,team,key,hash,json.writeValueAsString(receipt));return receipt;
    }
    private static Update normalize(Update input){if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.mode()==null || (input.mode()==Mode.UNKNOWN?input.sportId()!=null:input.sportId()==null))throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_SPORT_INVALID","请选择未填写或指定运动项目");if(input.sportId()!=null){try{if(!input.sportId().matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();Long.parseLong(input.sportId());}catch(NumberFormatException e){throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_SPORT_INVALID","运动项目编号无效");}}return input;}
    private String hash(Update body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"TEAM_SPORT_DRAFT_CHANGED","团队、来源或草稿版本已变化，请重新读取");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问团队");}
}
