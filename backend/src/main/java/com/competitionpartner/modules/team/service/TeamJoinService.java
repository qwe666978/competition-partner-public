package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.TeamApplicationDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.user.service.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

/** All future join entrances must use this membership transaction, not write members in controllers. */
@Service
public class TeamJoinService {
    private final TeamInvitationMapper invitations;
    private final AccountService accounts;
    private final TeamCompetitionAccess competitions;
    private final UserBlockService blocks;
    private final TeamMapper teams;
    private final TeamApplicationMapper requests;
    private final RecruitmentSubmissionMapper snapshots;
    private final PublicRecruitmentMapper publicTeams;
    private final TeamJoinMapper joins;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public TeamJoinService(AccountService accounts,TeamCompetitionAccess competitions,UserBlockService blocks,TeamMapper teams,
        TeamApplicationMapper requests,RecruitmentSubmissionMapper snapshots,PublicRecruitmentMapper publicTeams,
        TeamJoinMapper joins,NotificationService notifications,Clock clock,TeamInvitationMapper invitations) {
        this.invitations=invitations;
        this.accounts=accounts;this.competitions=competitions;this.blocks=blocks;this.teams=teams;this.requests=requests;
        this.snapshots=snapshots;this.publicTeams=publicTeams;this.joins=joins;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt approve(long actor,long teamId,long id,String key,Approve input) {
        accounts.me(actor);var known=requests.captainDetail(actor,teamId,id);if(known==null)throw missing();
        competitions.lock(known.scopeId);
        if(actor==known.applicantId)throw conflict("SELF_APPROVAL","不能批准自己的申请");
        var pair=blocks.lockPair(actor,known.applicantId);
        var team=requests.lockContext(teamId);if(team==null || team.captainId()!=actor)throw missing();
        var row=requests.lockCaptain(actor,teamId,id);if(row==null)throw missing();
        var body=new Approve(input.expectedVersion(),input.reason().strip(),input.eligibilityAcknowledged());
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
        String digest=hash(body);var old=teams.replay(actor,"TEAM_APPLICATION_APPROVE",id,key);
        if(old!=null){if(!digest.equals(old.requestHash))throw conflict("IDEMPOTENCY_CONFLICT","同键不能用于不同请求");return json.readValue(old.responseJson,Receipt.class);}
        return complete(actor,teamId,id,key,body,pair,team,row,"TEAM_APPLICATION_APPROVE",digest);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt accept(long actor,long id,String key,com.competitionpartner.modules.team.dto.TeamInvitationDtos.Accept input) {
        accounts.me(actor);var known=invitations.read(actor,id);
        if(known==null || known.applicantId!=actor)throw missing();
        competitions.lock(known.scopeId);var pair=blocks.lockPair(actor,known.recipientId);
        var team=requests.lockContext(known.teamId);var row=invitations.lock(actor,id);
        if(team==null || row==null || row.applicantId!=actor)throw missing();
        var clean=new com.competitionpartner.modules.team.dto.TeamInvitationDtos.Accept(input.expectedVersion(),input.expectedRecruitmentVersion(),input.reason().strip(),input.eligibilityAcknowledged(),input.confirmed());
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
        String digest=hash(clean);var old=teams.replay(actor,"TEAM_INVITATION_ACCEPT",id,key);
        if(old!=null){if(!digest.equals(old.requestHash))throw conflict("IDEMPOTENCY_CONFLICT","同键不能用于不同请求");return json.readValue(old.responseJson,Receipt.class);}
        if(!Boolean.TRUE.equals(clean.confirmed()))throw invalid();
        if(team.captainId()!=row.recipientId || clean.expectedRecruitmentVersion()!=row.recruitmentVersion)throw conflict("RECRUITMENT_CHANGED","队长或招募版本已变化，请重新取得邀请");
        return complete(actor,row.teamId,id,key,new Approve(clean.expectedVersion(),clean.reason(),clean.eligibilityAcknowledged()),pair,team,row,"TEAM_INVITATION_ACCEPT",digest);
    }
    private Receipt complete(long actor,long teamId,long id,String key,Approve body,UserBlockService.Pair pair,
        TeamApplicationMapper.TeamContext team,com.competitionpartner.modules.team.domain.TeamApplicationRow row,String operation,String digest) {
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(!"ACTIVE".equals(team.lifecycle()) || !"PENDING".equals(row.state) || row.version!=body.expectedVersion())throw conflict("APPLICATION_CHANGED","团队或申请状态、版本已变化");
        if(!"OPEN".equals(team.recruitmentStatus()))throw conflict("RECRUITMENT_CLOSED","团队已关闭招募，不能新增成员");
        if(!now.isBefore(row.expiresAt))throw conflict("APPLICATION_EXPIRED","申请已过截止");
        if(body.reason().isBlank() || !Boolean.TRUE.equals(body.eligibilityAcknowledged()))throw invalid();
        blocks.requireNewInteraction(pair);
        if(teams.occupied(row.scopeId,row.applicantId)>0)throw conflict("ACTIVE_SCOPE_CONFLICT","申请人在本届次赛道已有有效成员关系");
        if(team.approvedSubmissionId()==null || team.approvedSubmissionId()!=row.submissionId)throw conflict("RECRUITMENT_CHANGED","招募已审版本已变化");
        var source=snapshots.read(teamId,row.submissionId);
        if(joins.count(teamId)>=source.capacity)throw conflict("TEAM_FULL","团队席位已满");
        var rules=competitions.publicRecruitmentRules(row.scopeId,now);
        var visible=rules==null?null:publicTeams.detail(teamId,row.scopeId,rules,now);
        if(visible==null)throw conflict("RECRUITMENT_UNAVAILABLE","当前招募或赛事不允许新增成员");
        var position=snapshots.positions(row.submissionId).stream().filter(p->p.positionId()==row.positionId).findFirst().orElseThrow(()->conflict("POSITION_UNAVAILABLE","申请岗位不可用"));
        if(requests.occupiedPosition(teamId,row.positionId)>=position.targetCount())throw conflict("POSITION_FULL","该岗位席位已满");
        if(requests.missingHardSkills(row.applicantId,row.submissionId,row.positionId)>0)throw conflict("SKILL_REQUIREMENTS_NOT_MET","当前技能声明不满足岗位硬要求");
        var membership=new TeamJoinMapper.Membership();membership.teamId=teamId;membership.scopeId=row.scopeId;membership.userId=row.applicantId;membership.positionId=row.positionId;membership.joinedAt=now;
        try{joins.member(membership);joins.occupy(membership);}catch(DuplicateKeyException e){throw conflict("ACTIVE_SCOPE_CONFLICT","成员资格已被其他操作占用");}
        if(joins.close(id,"ACCEPTED",actor,body.reason(),now,membership.id)!=1 || requests.releasePending(id)!=1 || joins.advance(teamId,team.version())!=1)throw conflict("APPLICATION_CHANGED","请求或成员状态已变化");
        requests.event(id,2,actor,"ACCEPTED",body.reason(),now);teams.event(teamId,actor,"JOINED",team.version()+1,body.reason());
        if("INVITE".equals(row.requestType)) {
            notifications.publishTeamInvitation(row.applicantId,row.scopeId,source.competitionRevisionId,id,"ACCEPTED");
            notifications.publishTeamInvitation(team.captainId(),row.scopeId,source.competitionRevisionId,id,"ACCEPTED");
        } else {
            notifications.publishApplicationOutcome(row.applicantId,row.scopeId,source.competitionRevisionId,teamId,id,"ACCEPTED",false);
            notifications.publishApplicationOutcome(actor,row.scopeId,source.competitionRevisionId,teamId,id,"ACCEPTED",true);
        }
        // The scope lock excludes every existing writer in this scope; only request rows change here.
        for(var other:joins.pending(row.scopeId,row.applicantId)) {
            boolean invitation="INVITE".equals(other.requestType);
            String reason=invitation?"已在本届次赛道加入团队，原邀请失效":"已在本届次赛道加入团队，原申请失效";
            if(joins.close(other.id,"INVALIDATED",actor,reason,now,null)!=1 || requests.releasePending(other.id)!=1)throw conflict("APPLICATION_CHANGED","互斥申请已变化");
            requests.event(other.id,2,actor,"INVALIDATED",reason,now);
            var bound=snapshots.read(other.teamId,other.submissionId);
            if(invitation) {
                for(long recipient:new java.util.TreeSet<>(java.util.List.of(other.applicantId,other.recipientId,other.currentCaptainId)))
                    notifications.publishTeamInvitation(recipient,other.scopeId,bound.competitionRevisionId,other.id,"INVALIDATED");
            } else {
                notifications.publishApplicationOutcome(other.applicantId,other.scopeId,bound.competitionRevisionId,other.teamId,other.id,"INVALIDATED",false);
                notifications.publishApplicationOutcome(other.currentCaptainId,other.scopeId,bound.competitionRevisionId,other.teamId,other.id,"INVALIDATED",true);
            }
        }
        var receipt=new Receipt(Long.toString(id),Long.toString(teamId),2,"ACCEPTED");
        teams.remember(actor,operation,id,key,digest,json.writeValueAsString(receipt));return receipt;
    }
    private String hash(Object input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请填写原因、资格核对声明及合法操作标识");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可处理的本队申请");}
    private static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}
}
