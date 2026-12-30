package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.domain.TeamRow;
import com.competitionpartner.modules.team.dto.TeamDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

/** Ends station-side relationships only; never changes official registration or resume visibility. */
@Service
public class TeamLifecycleService {
    private final AccountService accounts;
    private final TeamCompetitionAccess competitions;
    private final TeamMapper teams;
    private final TeamDissolutionMapper dissolution;
    private final TeamJoinMapper joins;
    private final TeamApplicationMapper requests;
    private final CaptainTransferMapper transfers;
    private final RecruitmentSubmissionMapper submissions;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    public TeamLifecycleService(AccountService accounts, TeamCompetitionAccess competitions, TeamMapper teams,
        TeamDissolutionMapper dissolution, TeamJoinMapper joins, TeamApplicationMapper requests,
        CaptainTransferMapper transfers, RecruitmentSubmissionMapper submissions, NotificationService notifications, Clock clock) {
        this.accounts=accounts; this.competitions=competitions; this.teams=teams; this.dissolution=dissolution;
        this.joins=joins; this.requests=requests; this.transfers=transfers; this.submissions=submissions;
        this.notifications=notifications; this.clock=clock;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt dissolve(long actor, long id, String key, Dissolve input) {
        return end(actor,id,key,input,EndAction.DISSOLVED);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt complete(long actor,long id,String key,Complete input) {
        if(!Boolean.TRUE.equals(input.confirmed())) throw invalid();
        return end(actor,id,key,new Dissolve(input.expectedVersion(),input.reason()),EndAction.COMPLETED);
    }

    // Terminal states come only from server-owned actions, never from client input.
    private enum EndAction {
        DISSOLVED("TEAM_DISSOLVE","团队解散"), COMPLETED("TEAM_COMPLETE","队长标记站内合作完成");
        final String operation,label;
        EndAction(String operation,String label){this.operation=operation;this.label=label;}
    }
    private Receipt end(long actor,long id,String key,Dissolve input,EndAction action) {
        accounts.me(actor);
        var known=teams.own(actor,id);
        if(known==null) throw missing();
        // Every membership/request writer locks the competition scope before accounts and team.
        competitions.lock(known.scopeId);
        if(teams.lockUser(actor)==null) throw missing();
        var row=teams.lock(actor,id);
        if(row==null) throw missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}")) throw invalid();
        var body=new Dissolve(input.expectedVersion(),input.reason().strip());
        String digest=hash(body);
        var old=teams.replay(actor,action.operation,id,key);
        if(old!=null) {
            if(!digest.equals(old.requestHash)) throw conflict("IDEMPOTENCY_CONFLICT","同一操作标识不能用于不同请求");
            return json.readValue(old.responseJson,Receipt.class);
        }
        if(body.reason().isBlank()) throw invalid();
        if(!"ACTIVE".equals(row.lifecycle) || row.version!=body.expectedVersion())
            throw changed();
        var active=dissolution.activeUsers(id);
        if(!active.contains(actor)) throw changed();
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(teams.endTeam(id,row.version,now,body.reason(),action.name())!=1 || teams.release(id)!=active.size()
            || teams.endMember(id,now,body.reason())!=active.size()) throw changed();
        cancelSubmission(actor,row,now,action);
        invalidateRequests(actor,row,now,action);
        var transfer=transfers.pending(id);
        if(transfer!=null) {
            String reason=action.label+"，待处理队长转让失效";
            if(transfers.close(transfer.id,"INVALIDATED",actor,reason,now)!=1) throw changed();
            transfers.event(transfer.id,2,actor,"INVALIDATED",reason,now);
            notifications.publishCaptainTransfer(transfer.fromUserId,row.scopeId,row.creationRevisionId,transfer.id,"INVALIDATED");
            notifications.publishCaptainTransfer(transfer.toUserId,row.scopeId,row.creationRevisionId,transfer.id,"INVALIDATED");
        }
        teams.event(id,actor,action.name(),row.version+1,body.reason());
        for(long user:active) {
            if(action==EndAction.COMPLETED) notifications.publishTeamCompletion(user,row.scopeId,row.creationRevisionId,id,row.version+1);
            else notifications.publishTeam(user,row.scopeId,row.creationRevisionId,id,row.version+1,true);
        }
        var result=new Receipt(Long.toString(id),row.version+1,action.name());
        teams.remember(actor,action.operation,id,key,digest,json.writeValueAsString(result));
        return result;
    }

    private void cancelSubmission(long actor,TeamRow team,Instant now,EndAction action) {
        Long pending=submissions.pending(team.id);
        if(pending==null) return;
        var snapshot=submissions.read(team.id,pending);
        if(submissions.close(team.id,pending,"CANCELLED",actor,action.label+"，取消待处理提交",now)!=1) throw changed();
        var recipients=new TreeSet<Long>(List.of(actor,snapshot.submittedBy));
        if(snapshot.claimedBy!=null) recipients.add(snapshot.claimedBy);
        for(long user:recipients) {
            if(action==EndAction.COMPLETED) notifications.publishCompletionSubmissionCancellation(user,team.scopeId,snapshot.competitionRevisionId,pending);
            else notifications.publishTeamSubmission(user,team.scopeId,snapshot.competitionRevisionId,team.id,pending,"CANCELLED");
        }
    }

    private void invalidateRequests(long actor,TeamRow team,Instant now,EndAction action) {
        for(var request:dissolution.pendingRequests(team.id)) {
            String reason=action.label+"，待处理组队请求失效";
            if(joins.close(request.id,"INVALIDATED",actor,reason,now,null)!=1 || requests.releasePending(request.id)!=1)
                throw changed();
            requests.event(request.id,2,actor,"INVALIDATED",reason,now);
            var source=submissions.read(team.id,request.submissionId);
            var recipients=new TreeSet<Long>(List.of(request.applicantId,team.captainId));
            if("INVITE".equals(request.requestType)) recipients.add(request.recipientId);
            for(long user:recipients) {
                if(action==EndAction.COMPLETED) notifications.publishCompletedRequest(user,team.scopeId,source.competitionRevisionId,
                    team.id,request.id,"INVITE".equals(request.requestType),user==team.captainId);
                else notifications.publishDissolvedRequest(user,team.scopeId,source.competitionRevisionId,
                    team.id,request.id,"INVITE".equals(request.requestType),user==team.captainId);
            }
        }
    }

    private String hash(Object body) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到该团队"); }
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","请填写结束原因、版本及合法操作标识"); }
    private static ApiException changed() { return conflict("TEAM_STATE_CONFLICT","团队状态、版本或成员关系已变化，请重新读取"); }
    private static ApiException conflict(String code,String message) { return new ApiException(HttpStatus.CONFLICT,code,message); }
}
