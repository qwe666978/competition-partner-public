package com.competitionpartner.modules.team.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.domain.TeamApplicationRow;
import com.competitionpartner.modules.team.domain.TeamRequestStatusFilter;
import com.competitionpartner.modules.team.dto.TeamApplicationDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.user.service.AccountService;
import com.competitionpartner.modules.user.service.UserBlockService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class TeamApplicationService {
    private final TeamApplicationMapper requests;
    private final TeamMapper teams;
    private final RecruitmentSubmissionMapper snapshots;
    private final PublicRecruitmentMapper publicTeams;
    private final TeamCompetitionAccess competitions;
    private final UserBlockService blocks;
    private final AccountService accounts;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public TeamApplicationService(TeamApplicationMapper requests,TeamMapper teams,RecruitmentSubmissionMapper snapshots,
        PublicRecruitmentMapper publicTeams,TeamCompetitionAccess competitions,UserBlockService blocks,
        AccountService accounts,NotificationService notifications,Clock clock) {
        this.requests=requests;this.teams=teams;this.snapshots=snapshots;this.publicTeams=publicTeams;
        this.competitions=competitions;this.blocks=blocks;this.accounts=accounts;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt submit(long actor,long teamId,String key,Submit input) {
        accounts.me(actor);
        var known=requests.context(teamId);if(known==null)throw missing();
        competitions.lock(known.scopeId());
        var fresh=requests.context(teamId);if(fresh==null)throw missing();
        if(fresh.captainId()==actor)throw conflict("SELF_APPLICATION","队长不能向自己的团队申请");
        var pair=blocks.lockPair(actor,fresh.captainId());
        var team=requests.lockContext(teamId);if(team==null || team.captainId()!=fresh.captainId())throw missing();
        var body=new Submit(input.expectedRecruitmentVersion(),input.positionCode(),input.message().strip(),input.eligibilityAcknowledged());
        var previous=replay(actor,"TEAM_APPLICATION_SUBMIT",teamId,key,body);if(previous!=null)return previous;
        var now=now();var rules=competitions.publicRecruitmentRules(team.scopeId(),now);
        var recruitment=rules==null?null:publicTeams.detail(teamId,team.scopeId(),rules,now);
        if(recruitment==null)throw missing();
        if(recruitment.recruitmentVersion!=body.expectedRecruitmentVersion())throw conflict("RECRUITMENT_CHANGED","招募版本已变化，请重新核对岗位");
        blocks.requireNewInteraction(pair);
        if(teams.occupied(team.scopeId(),actor)>0)throw conflict("ACTIVE_SCOPE_CONFLICT","你在该届次赛道已有有效团队关系");
        if(!Boolean.TRUE.equals(body.eligibilityAcknowledged()) || body.message().isBlank())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请填写说明并核对资格原文");
        var position=snapshots.positions(recruitment.submissionId).stream().filter(p -> p.code().equals(body.positionCode())).findFirst()
            .orElseThrow(() -> conflict("POSITION_UNAVAILABLE","未找到本版本可申请的岗位"));
        if(requests.occupiedPosition(teamId,position.positionId())>=position.targetCount())throw conflict("POSITION_FULL","该岗位当前没有空缺");
        if(requests.missingHardSkills(actor,recruitment.submissionId,position.positionId())>0)throw conflict("SKILL_REQUIREMENTS_NOT_MET","当前技能声明不满足已填写的岗位硬要求");
        if(requests.pending(teamId,actor)>0)throw conflict("APPLICATION_PENDING","你对该团队已有待处理请求");
        var row=new TeamApplicationRow();row.teamId=teamId;row.scopeId=team.scopeId();row.submissionId=recruitment.submissionId;
        row.applicantId=actor;row.recipientId=team.captainId();row.positionId=position.positionId();row.message=body.message();row.createdAt=now;row.expiresAt=recruitment.recruitmentDeadline;
        requests.create(row);requests.reservePending(row);requests.event(row.id,1,actor,"SUBMITTED",null,now);
        notifications.publishTeamApplication(row.recipientId,row.scopeId,recruitment.competitionRevisionId,row.id,"PENDING");
        return remember(actor,"TEAM_APPLICATION_SUBMIT",teamId,key,body,new Receipt(row.id.toString(),Long.toString(teamId),1,"PENDING"));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt withdraw(long actor,long id,String key,Withdraw input) {
        accounts.me(actor);var known=requests.own(actor,id);if(known==null)throw missing();
        competitions.lock(known.scopeId);if(teams.lockUser(actor)==null)throw missing();
        var currentTeam=requests.lockContext(known.teamId);var row=requests.lockOwn(actor,id);if(row==null || currentTeam==null)throw missing();
        var body=new Withdraw(input.expectedVersion(),input.reason().strip());
        var previous=replay(actor,"TEAM_APPLICATION_WITHDRAW",id,key,body);if(previous!=null)return previous;
        if(!"PENDING".equals(row.state) || row.version!=body.expectedVersion())throw conflict("APPLICATION_CHANGED","申请状态或版本已变化");
        if(body.reason().isBlank())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请填写撤回原因");
        var now=now();
        if(requests.withdraw(actor,id,row.version,body.reason(),now)!=1 || requests.releasePending(id)!=1)throw conflict("APPLICATION_CHANGED","待处理请求已变化");
        requests.event(id,row.version+1,actor,"WITHDRAWN",body.reason(),now);
        var source=snapshots.read(row.teamId,row.submissionId);
        notifications.publishTeamApplication(currentTeam.captainId(),row.scopeId,source.competitionRevisionId,id,"WITHDRAWN");
        return remember(actor,"TEAM_APPLICATION_WITHDRAW",id,key,body,new Receipt(Long.toString(id),Long.toString(row.teamId),row.version+1,"WITHDRAWN"));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor,int page,int size,TeamRequestStatusFilter filter) {
        accounts.me(actor);if(page<1 || size<1 || size>50)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","页码从1开始，每页1至50条");
        var now=now();
        return new Page(requests.list(actor,size,((long)page-1)*size,filter,now).stream().map(row->view(row,now)).toList(),page,size,requests.count(actor,filter,now));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt reject(long actor,long teamId,long id,String key,Reject input) {
        accounts.me(actor);var known=requests.captainDetail(actor,teamId,id);if(known==null)throw missing();
        competitions.lock(known.scopeId);if(teams.lockUser(actor)==null)throw missing();
        var team=requests.lockContext(teamId);if(team==null || team.captainId()!=actor)throw missing();
        var row=requests.lockCaptain(actor,teamId,id);if(row==null)throw missing();
        var body=new Reject(input.expectedVersion(),input.reason().strip());
        var old=replay(actor,"TEAM_APPLICATION_REJECT",id,key,body);if(old!=null)return old;
        var now=now();
        if(!"ACTIVE".equals(team.lifecycle()) || !"PENDING".equals(row.state) || row.version!=body.expectedVersion())throw conflict("APPLICATION_CHANGED","团队或申请状态、版本已变化");
        if(!now.isBefore(row.expiresAt))throw conflict("APPLICATION_EXPIRED","申请截止已过，不能再拒绝");
        if(body.reason().isBlank())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请填写拒绝原因");
        if(requests.reject(actor,teamId,id,row.version,body.reason(),now)!=1 || requests.releasePending(id)!=1)throw conflict("APPLICATION_CHANGED","申请已变化");
        requests.event(id,row.version+1,actor,"REJECTED",body.reason(),now);
        var source=snapshots.read(teamId,row.submissionId);
        notifications.publishApplicationRejection(row.applicantId,row.scopeId,source.competitionRevisionId,id);
        return remember(actor,"TEAM_APPLICATION_REJECT",id,key,body,new Receipt(Long.toString(id),Long.toString(teamId),row.version+1,"REJECTED"));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Item detail(long actor,long id) {
        accounts.me(actor);var row=requests.own(actor,id);if(row==null)throw missing();return view(row,now());
    }
    private Item view(TeamApplicationRow row,Instant now) {
        var rules=competitions.publicRecruitmentRules(row.scopeId,now);
        var visible=rules==null?null:publicTeams.detail(row.teamId,row.scopeId,rules,now);
        boolean available=visible!=null;
        return new Item(row.id.toString(),Long.toString(row.teamId),Long.toString(row.scopeId),row.recruitmentVersion,row.positionCode,row.message,
            row.state,row.version,row.createdAt,row.expiresAt,!now.isBefore(row.expiresAt),available,row.closedAt,row.closeReason,
            visible!=null && visible.submissionId==row.submissionId);
    }
    private Receipt replay(long actor,String op,long target,String key,Object input) {
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供合法操作标识");
        var old=teams.replay(actor,op,target,key);if(old==null)return null;
        if(!hash(input).equals(old.requestHash))throw conflict("IDEMPOTENCY_CONFLICT","同键不能用于不同请求");
        return json.readValue(old.responseJson,Receipt.class);
    }
    private Receipt remember(long actor,String op,long target,String key,Object input,Receipt result){teams.remember(actor,op,target,key,hash(input),json.writeValueAsString(result));return result;}
    private String hash(Object input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可处理的申请或招募");}
    private static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}
}
