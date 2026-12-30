package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.domain.TeamRow;
import com.competitionpartner.modules.team.domain.TeamInvitationDirection;
import com.competitionpartner.modules.team.domain.TeamRequestStatusFilter;
import com.competitionpartner.modules.team.mapper.TeamApplicationMapper;
import com.competitionpartner.modules.team.mapper.TeamInvitationMapper;
import com.competitionpartner.modules.team.dto.TeamDtos.*;
import com.competitionpartner.modules.team.mapper.TeamMapper;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class TeamService {
    private final TeamMapper teams; private final TeamCompetitionAccess competitions;
    private final AccountService accounts; private final NotificationService notifications; private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    private final TeamApplicationMapper applications;
    private final TeamInvitationMapper invitations;
    public TeamService(TeamMapper teams,TeamCompetitionAccess competitions,AccountService accounts,
            NotificationService notifications,Clock clock,TeamApplicationMapper applications,TeamInvitationMapper invitations) {
        this.teams=teams;
        this.competitions=competitions;
        this.accounts=accounts;
        this.notifications=notifications;
        this.clock=clock;
        this.applications=applications;
        this.invitations=invitations;
    }

    /** 首页只读本人列表的计数，不预取申请理由、邀请内容或成员信息。待处理含过期未结案。 */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Summary summary(long actor) {
        accounts.me(actor);
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        return new Summary(teams.count(actor),
            applications.count(actor,TeamRequestStatusFilter.PENDING,now),
            invitations.count(actor,TeamRequestStatusFilter.PENDING,now,TeamInvitationDirection.RECEIVED));
    }
    @Transactional(readOnly=true)
    public Detail detail(long actor,long id){accounts.me(actor);return view(requireOwn(actor,id));}
    @Transactional(readOnly=true)
    public Page list(long actor,int page,int size){accounts.me(actor);if(page<1 || size<1 || size>50)bad("分页须从1开始，每页最多50条");return new Page(teams.list(actor,size,((long)page-1)*size).stream().map(TeamService::view).toList(),page,size,teams.count(actor));}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt create(long actor,long scope,String key,Create input){
        accounts.me(actor);competitions.lock(scope);lockUser(actor);
        var p=new Create(input.expectedCompetitionRevisionId(),input.name().strip(),input.goal().strip(),input.capacity(),input.recruitmentDeadline().truncatedTo(ChronoUnit.MICROS),input.eligibilityAcknowledged());
        var old=replay(actor,"TEAM_CREATE",scope,key,p);if(old!=null)return old;
        Instant now=now();var rules=competitions.requireCreation(scope,p.expectedCompetitionRevisionId(),now);
        if(p.name().isBlank() || p.goal().isBlank() || !Boolean.TRUE.equals(p.eligibilityAcknowledged()))bad("请填写团队信息并核对资格原文");
        if(p.capacity()<rules.minimum() || p.capacity()>rules.maximum() || !p.recruitmentDeadline().isAfter(now) || p.recruitmentDeadline().isAfter(rules.closesAt()))bad("容量须符合赛事规则，招募截止须在未来且不晚于报名截止");
        if(teams.occupied(scope,actor)!=0)conflict("你在该届次赛道已有有效团队关系");
        var row=new TeamRow();row.scopeId=scope;row.captainId=actor;row.creationRevisionId=rules.revision();teams.create(row);
        teams.revision(row.id,p);teams.member(row.id,scope,actor,now);teams.occupy(row.id);teams.event(row.id,actor,"CREATED",1,null);
        notifications.publishTeam(actor,scope,rules.revision(),row.id,1,false);
        return remember(actor,"TEAM_CREATE",scope,key,p,new Receipt(row.id.toString(),1,"ACTIVE"));
    }
    private void lockUser(long actor){if(teams.lockUser(actor)==null)missing();}
    private TeamRow requireOwn(long actor,long id){var row=teams.own(actor,id);if(row==null)missing();return row;}
    private Receipt replay(long actor,String operation,long target,String key,Object request){
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))bad("请提供合法Idempotency-Key");
        var old=teams.replay(actor,operation,target,key);if(old==null)return null;
        if(!old.requestHash.equals(hash(request)))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同一操作标识不能用于不同请求");return json.readValue(old.responseJson,Receipt.class);
    }
    private Receipt remember(long actor,String op,long target,String key,Object input,Receipt result){teams.remember(actor,op,target,key,hash(input),json.writeValueAsString(result));return result;}
    private String hash(Object input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static Detail view(TeamRow r){return new Detail(r.id.toString(),Long.toString(r.scopeId),Long.toString(r.sourceRevisionId()),r.name,r.goal,r.capacity,r.recruitmentDeadline,r.reviewStatus,r.lifecycle,r.version,r.memberCount,r.createdAt,r.endedAt,r.endReason,r.recruitmentStatus,Long.toString(r.creationRevisionId),r.categoryCode);}
    private static void bad(String text){throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR",text);}
    private static void conflict(String text){throw new ApiException(HttpStatus.CONFLICT,"TEAM_STATE_CONFLICT",text);}
    private static void missing(){throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到该团队");}
}
