package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.dto.PositionSportLevelDtos.*;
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
public class PositionSportLevelDraftService {
    private static final String OPERATION="TEAM_POSITION_SPORT_LEVEL_DRAFT_SAVE";
    private final TeamService access;
    private final TeamMapper teams;
    private final RecruitmentMapper drafts;
    private final PositionSportMapper mapper;
    private final PositionSportLevelMapper levels;
    private final PositionSportLevelRules sportRules;
    private final TeamCompetitionAccess competitions;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public PositionSportLevelDraftService(TeamService access,TeamMapper teams,RecruitmentMapper drafts,
            PositionSportMapper mapper,PositionSportLevelMapper levels,PositionSportLevelRules sportRules,TeamCompetitionAccess competitions,
            NotificationService notifications,Clock clock){
        this.access=access;this.teams=teams;this.drafts=drafts;this.mapper=mapper;this.levels=levels;this.sportRules=sportRules;
        this.competitions=competitions;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Draft read(long actor,long team,String code){
        var owned=access.detail(actor,team);var p=position(team,code);
        if(p.retiredAt()!=null)throw missing();
        return new Draft(owned.id(),owned.version(),owned.reviewStatus(),owned.lifecycle(),Long.toString(p.id()),
                p.code(),p.title(),p.draftEnabled(),sportRules.draft(p.id()));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public TeamDtos.Receipt save(long actor,long team,String code,String key,Update input){
        var known=access.detail(actor,team);competitions.lock(Long.parseLong(known.scopeId()));
        if(teams.lockUser(actor)==null)throw missing();
        var locked=teams.lock(actor,team);if(locked==null)throw missing();
        var p=position(team,code);
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供合法操作标识");
        var body=PositionSportLevelValidation.normalize(input);String hash=hash(body);
        var previous=teams.replay(actor,OPERATION,p.id(),key);
        if(previous!=null){
            if(!hash.equals(previous.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同键不能用于不同岗位运动水平要求");
            return json.readValue(previous.responseJson,TeamDtos.Receipt.class);
        }
        var current=access.detail(actor,team);
        if(p.retiredAt()!=null || !"ACTIVE".equals(locked.lifecycle) || !"DRAFT".equals(current.reviewStatus()) || locked.version==Long.MAX_VALUE || locked.version!=body.expectedVersion() || current.memberCount()<1 || current.memberCount()>current.capacity())throw changed();
        var now=clock.instant();var source=competitions.requireCreation(locked.scopeId,locked.sourceRevisionId(),now);
        if(current.capacity()<source.minimum() || current.capacity()>source.maximum() || !current.recruitmentDeadline().isAfter(now) || current.recruitmentDeadline().isAfter(source.closesAt()))throw changed();
        Long sport=null;
        if(body.mode()!=Mode.UNKNOWN){
            if(!p.draftEnabled())throw changed();
            sport=sportRules.requireSelection(team,source.categoryCode(),body);
        }
        levels.clear(p.id());
        if(sport!=null){
            levels.put(p.id(),team,new PositionSportLevelMapper.Row(sport,body.mode(),body.hardRequired(),body.scaleId()==null?null:Long.parseLong(body.scaleId()),body.minimumIndex(),body.maximumIndex(),body.targetIndex()));
        }
        if(drafts.version(team,locked.version)!=1)throw changed();
        drafts.event(team,locked.version+1,actor);
        notifications.publishTeamDraft(actor,locked.scopeId,locked.sourceRevisionId(),team,locked.version+1);
        var receipt=new TeamDtos.Receipt(Long.toString(team),locked.version+1,"ACTIVE");
        teams.remember(actor,OPERATION,p.id(),key,hash,json.writeValueAsString(receipt));return receipt;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Available available(long actor,long team,String code){
        var owned=access.detail(actor,team);var p=position(team,code);
        if(p.retiredAt()!=null)throw missing();
        if(!p.draftEnabled() || !"ACTIVE".equals(owned.lifecycle()) || !"DRAFT".equals(owned.reviewStatus()))throw changed();
        var source=competitions.requireCreation(Long.parseLong(owned.scopeId()),Long.parseLong(owned.competitionRevisionId()),clock.instant());
        if(!"SPORTS".equals(source.categoryCode()))throw new ApiException(HttpStatus.BAD_REQUEST,"POSITION_SPORT_LEVEL_DOMAIN_UNSUPPORTED","体育水平要求仅适用于体育赛事");
        return sportRules.available(team,owned.version(),p.id(),p.code());
    }
    private PositionSportMapper.PositionRow position(long team,String code){
        var p=mapper.position(team,code);if(p==null || !p.code().equals(code))throw missing();return p;
    }
    private String hash(Update body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问岗位");}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"POSITION_SPORT_LEVEL_DRAFT_CHANGED","岗位、团队、来源或草稿版本变化，请重新读取");}
}
