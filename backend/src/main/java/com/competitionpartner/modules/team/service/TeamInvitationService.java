package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.domain.TeamApplicationRow;
import com.competitionpartner.modules.team.domain.TeamRequestStatusFilter;
import com.competitionpartner.modules.team.domain.TeamInvitationDirection;
import com.competitionpartner.modules.team.dto.TeamInvitationDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.user.mapper.InvitationSettingsMapper;
import com.competitionpartner.modules.user.service.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

/** Invitation intents never create members; a later acceptance entrance must use TeamJoinService. */
@Service
public class TeamInvitationService {
    private final TeamInvitationMapper invitations;
    private final TeamApplicationMapper requests;
    private final TeamMapper teams;
    private final RecruitmentSubmissionMapper snapshots;
    private final PublicRecruitmentMapper publicTeams;
    private final TeamCompetitionAccess competitions;
    private final UserBlockService blocks;
    private final AccountService accounts;
    private final InvitationSettingsMapper settings;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public TeamInvitationService(TeamInvitationMapper invitations,TeamApplicationMapper requests,TeamMapper teams,
        RecruitmentSubmissionMapper snapshots,PublicRecruitmentMapper publicTeams,TeamCompetitionAccess competitions,
        UserBlockService blocks,AccountService accounts,InvitationSettingsMapper settings,NotificationService notifications,Clock clock) {
        this.invitations=invitations;this.requests=requests;this.teams=teams;this.snapshots=snapshots;this.publicTeams=publicTeams;
        this.competitions=competitions;this.blocks=blocks;this.accounts=accounts;this.settings=settings;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt create(long actor,long teamId,String key,Create input) {
        accounts.me(actor);
        var known=teams.own(actor,teamId);if(known==null)throw missing();
        competitions.lock(known.scopeId);
        if(actor==input.targetUserId())throw conflict("SELF_INVITATION","不能向自己发出组队邀请");
        UserBlockService.Pair pair;
        try{pair=blocks.lockPair(actor,input.targetUserId());}catch(ApiException e){if(e.status()==HttpStatus.NOT_FOUND)throw missing();throw e;}
        var team=requests.lockContext(teamId);if(team==null || team.captainId()!=actor)throw missing();
        var body=new Create(input.targetUserId(),input.expectedRecruitmentVersion(),input.positionCode(),input.message().strip(),input.eligibilityAcknowledged());
        var old=replay(actor,"TEAM_INVITATION_CREATE",teamId,key,body);if(old!=null)return old;
        // User row locks also serialize this decision with the recipient changing their invitation setting.
        var preference=settings.read(body.targetUserId());
        if(preference==null || !preference.enabled() || !"ACTIVE".equals(pair.target().status()))throw missing();
        blocks.requireNewInteraction(pair);
        var now=now();var rules=competitions.publicRecruitmentRules(team.scopeId(),now);
        var recruitment=rules==null?null:publicTeams.detail(teamId,team.scopeId(),rules,now);
        if(recruitment==null)throw missing();
        if(recruitment.recruitmentVersion!=body.expectedRecruitmentVersion())throw conflict("RECRUITMENT_CHANGED","招募版本已变化，请重新核对岗位");
        if(!Boolean.TRUE.equals(body.eligibilityAcknowledged()) || body.message().isBlank())throw invalid();
        if(teams.occupied(team.scopeId(),body.targetUserId())>0)throw conflict("ACTIVE_SCOPE_CONFLICT","受邀者在本届次赛道已有有效成员关系");
        var position=snapshots.positions(recruitment.submissionId).stream().filter(p->p.code().equals(body.positionCode())).findFirst()
            .orElseThrow(()->conflict("POSITION_UNAVAILABLE","本版本没有该招募岗位"));
        if(requests.occupiedPosition(teamId,position.positionId())>=position.targetCount())throw conflict("POSITION_FULL","该岗位当前没有空缺");
        if(requests.missingHardSkills(body.targetUserId(),recruitment.submissionId,position.positionId())>0)
            throw conflict("SKILL_REQUIREMENTS_NOT_MET","受邀者当前技能声明不满足岗位硬要求");
        if(requests.pending(teamId,body.targetUserId())>0)throw conflict("TEAM_REQUEST_PENDING","同队同用户已有待处理申请或邀请");
        var row=new TeamApplicationRow();row.teamId=teamId;row.scopeId=team.scopeId();row.submissionId=recruitment.submissionId;
        row.applicantId=body.targetUserId();row.recipientId=actor;row.positionId=position.positionId();row.message=body.message();row.createdAt=now;row.expiresAt=recruitment.recruitmentDeadline;
        invitations.create(row);requests.reservePending(row);requests.event(row.id,1,actor,"INVITED",null,now);
        notifyParticipants(row,actor,"PENDING");
        return remember(actor,"TEAM_INVITATION_CREATE",teamId,key,body,new Receipt(row.id.toString(),Long.toString(teamId),1,"PENDING"));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt close(long actor,long id,String key,Close input,boolean withdraw) {
        accounts.me(actor);var known=invitations.read(actor,id);if(known==null)throw missing();
        competitions.lock(known.scopeId);if(teams.lockUser(actor)==null)throw missing();
        var team=requests.lockContext(known.teamId);var row=invitations.lock(actor,id);if(row==null || team==null)throw missing();
        if(withdraw ? actor!=row.recipientId && actor!=team.captainId() : actor!=row.applicantId)throw missing();
        var body=new Close(input.expectedVersion(),input.reason().strip());
        String operation=withdraw?"TEAM_INVITATION_WITHDRAW":"TEAM_INVITATION_REJECT";
        var old=replay(actor,operation,id,key,body);if(old!=null)return old;
        if(!"PENDING".equals(row.state) || row.version!=body.expectedVersion())throw conflict("INVITATION_CHANGED","邀请状态或版本已变化");
        if(body.reason().isBlank())throw invalid();
        String state=withdraw?"WITHDRAWN":"REJECTED";var now=now();
        if(invitations.close(id,row.version,actor,state,body.reason(),now)!=1 || requests.releasePending(id)!=1)
            throw conflict("INVITATION_CHANGED","邀请或待处理占用已变化");
        requests.event(id,row.version+1,actor,state,body.reason(),now);notifyParticipants(row,team.captainId(),state);
        return remember(actor,operation,id,key,body,new Receipt(Long.toString(id),Long.toString(row.teamId),row.version+1,state));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor,int page,int size,TeamRequestStatusFilter filter) {
        return list(actor,page,size,filter,TeamInvitationDirection.ALL);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor,int page,int size,TeamRequestStatusFilter filter,TeamInvitationDirection direction) {
        accounts.me(actor);if(page<1 || size<1 || size>50)throw invalid();
        var now=now();
        return new Page(invitations.list(actor,size,((long)page-1)*size,filter,now,direction).stream().map(row->view(row,now)).toList(),page,size,invitations.count(actor,filter,now,direction));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Item detail(long actor,long id) {accounts.me(actor);var row=invitations.read(actor,id);if(row==null)throw missing();return view(row,now());}
    private Item view(TeamApplicationRow row,Instant now) {
        var rules=competitions.publicRecruitmentRules(row.scopeId,now);
        var visible=rules==null?null:publicTeams.detail(row.teamId,row.scopeId,rules,now);
        boolean available=visible!=null && visible.submissionId==row.submissionId && row.currentCaptainId==row.recipientId;
        return new Item(row.id.toString(),Long.toString(row.teamId),Long.toString(row.scopeId),Long.toString(row.recipientId),Long.toString(row.applicantId),Long.toString(row.currentCaptainId),
            row.recruitmentVersion,row.positionCode,row.message,row.state,row.version,row.createdAt,row.expiresAt,!now.isBefore(row.expiresAt),available,
            row.currentCaptainId==row.recipientId,row.closedAt,row.closeReason);
    }
    private void notifyParticipants(TeamApplicationRow row,long currentCaptain,String state) {
        var source=snapshots.read(row.teamId,row.submissionId);
        for(long recipient:new TreeSet<>(List.of(row.applicantId,row.recipientId,currentCaptain)))
            notifications.publishTeamInvitation(recipient,row.scopeId,source.competitionRevisionId,row.id,state);
    }
    private Receipt replay(long actor,String op,long target,String key,Object input) {
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
        var old=teams.replay(actor,op,target,key);if(old==null)return null;
        if(!hash(input).equals(old.requestHash))throw conflict("IDEMPOTENCY_CONFLICT","同键不能用于不同请求");
        return json.readValue(old.responseJson,Receipt.class);
    }
    private Receipt remember(long actor,String op,long target,String key,Object input,Receipt result) {teams.remember(actor,op,target,key,hash(input),json.writeValueAsString(result));return result;}
    private String hash(Object input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可处理的邀请、对象或本队招募");}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请填写合法参数、原因或操作标识");}
    private static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}
}
