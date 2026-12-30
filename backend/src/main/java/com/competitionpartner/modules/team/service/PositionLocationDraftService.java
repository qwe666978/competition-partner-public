package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class PositionLocationDraftService {
    private static final String OPERATION="TEAM_POSITION_LOCATION_DRAFT_SAVE";
    private final TeamService access;
    private final TeamMapper teams;
    private final RecruitmentMapper drafts;
    private final PositionLocationMapper requirements;
    private final TeamCompetitionAccess competitions;
    private final NotificationService notifications;
    private final Clock clock;
    private final PositionLocationRules locationRules;
    private final ObjectMapper json=new ObjectMapper();
    public PositionLocationDraftService(TeamService access,TeamMapper teams,RecruitmentMapper drafts,PositionLocationMapper requirements,
            TeamCompetitionAccess competitions,NotificationService notifications,Clock clock,PositionLocationRules locationRules) {
        this.locationRules=locationRules;this.access=access;this.teams=teams;this.drafts=drafts;this.requirements=requirements;this.competitions=competitions;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Draft read(long actor,long team) {
        var owned=access.detail(actor,team);
        var positions=requirements.positions(team).stream().map(locationRules::draft).toList();
        return new Draft(owned.id(),owned.version(),owned.reviewStatus(),owned.lifecycle(),positions);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public TeamDtos.Receipt save(long actor,long team,String key,Update input) {
        var known=access.detail(actor,team);
        competitions.lock(Long.parseLong(known.scopeId()));
        if(teams.lockUser(actor)==null)throw missing();
        var locked=teams.lock(actor,team);if(locked==null)throw missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供合法操作标识");
        var body=PositionLocationValidation.normalize(input);
        var hash=hash(body);var previous=teams.replay(actor,OPERATION,team,key);
        if(previous!=null) {
            if(!hash.equals(previous.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同键不能用于不同岗位地点条件");
            return json.readValue(previous.responseJson,TeamDtos.Receipt.class);
        }
        var current=access.detail(actor,team);
        if(!"ACTIVE".equals(locked.lifecycle) || !"DRAFT".equals(current.reviewStatus()) || locked.version==Long.MAX_VALUE || locked.version!=body.expectedVersion()
            || current.memberCount()<1 || current.memberCount()>current.capacity())throw changed();
        var now=clock.instant();var rules=competitions.requireCreation(locked.scopeId,locked.sourceRevisionId(),now);
        if(!PositionLocationRules.supports(rules.categoryCode()))throw PositionLocationRules.domain();
        if(current.capacity()<rules.minimum() || current.capacity()>rules.maximum() || !current.recruitmentDeadline().isAfter(now) || current.recruitmentDeadline().isAfter(rules.closesAt()))throw changed();
        var active=requirements.positions(team).stream().sorted(Comparator.comparing(PositionLocationMapper.PositionRow::code)).toList();
        if(!active.stream().map(PositionLocationMapper.PositionRow::code).toList().equals(body.positions().stream().map(PositionInput::positionCode).toList()))throw PositionLocationValidation.invalid();
        locationRules.requireEnabled(body.positions().stream().flatMap(p->p.cityIds().stream()).map(Long::parseLong).toList());
        for(int i=0;i<active.size();i++) {
            long position=active.get(i).positionId();var value=body.positions().get(i);var rule=value.mode();
            requirements.clear(position);
            if(rule!=Mode.UNKNOWN){requirements.put(position,rule);int slot=0;for(var id:value.cityIds())requirements.city(position,Long.parseLong(id),++slot);}
        }
        if(drafts.version(team,locked.version)!=1)throw changed();
        drafts.event(team,locked.version+1,actor);
        notifications.publishTeamDraft(actor,locked.scopeId,locked.sourceRevisionId(),team,locked.version+1);
        var receipt=new TeamDtos.Receipt(Long.toString(team),locked.version+1,"ACTIVE");
        teams.remember(actor,OPERATION,team,key,hash,json.writeValueAsString(receipt));return receipt;
    }
    private String hash(Update body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"POSITION_LOCATION_DRAFT_CHANGED","岗位、团队、来源或草稿版本已变化，请重新读取");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问团队");}
}
