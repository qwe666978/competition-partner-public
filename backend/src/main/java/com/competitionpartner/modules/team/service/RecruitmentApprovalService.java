package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.RecruitmentReviewDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class RecruitmentApprovalService {
    private static final String OPERATION="TEAM_RECRUITMENT_APPROVE";
    private final RecruitmentReviewService access;
    private final RecruitmentReadinessService readiness;
    private final RecruitmentReviewMapper reviews;
    private final TeamMapper teams;
    private final NotificationService notifications;
    private final Clock clock;
    private final PositionDraftService positions;
    private final ObjectMapper json=new ObjectMapper();
    public RecruitmentApprovalService(RecruitmentReviewService access,RecruitmentReadinessService readiness,
            RecruitmentReviewMapper reviews,TeamMapper teams,NotificationService notifications,Clock clock,PositionDraftService positions) {
        this.positions=positions;this.access=access;this.readiness=readiness;this.reviews=reviews;this.teams=teams;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Approval approve(long actor,long id,String key,Approve input) {
        var context=access.lockForReview(actor,id);var row=context.submission();var team=context.team();
        if(!Objects.equals(row.claimedBy,actor))throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可处理的招募任务");
        var checks=input.checks();
        if(checks==null || !Boolean.TRUE.equals(checks.sourceChecked()) || !Boolean.TRUE.equals(checks.eligibilityChecked())
            || !Boolean.TRUE.equals(checks.positionsChecked()) || !Boolean.TRUE.equals(checks.contentSafetyChecked()))
            invalid("请逐项完成人工审查确认");
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))invalid("请提供合法操作标识");
        var request=new Approve(input.expectedVersion(),input.reason().strip(),checks);
        if(request.reason().isBlank())invalid("请填写审核说明");
        var previous=teams.replay(actor,OPERATION,id,key);
        if(previous!=null){if(!hash(request).equals(previous.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同键不能用于不同请求");return json.readValue(previous.responseJson,Approval.class);}
        if(!"ACTIVE".equals(team.lifecycle) || !"PENDING".equals(row.state) || row.reviewVersion!=request.expectedVersion())conflict("任务状态或审核版本已变化");
        var current=readiness.inspect(actor,id);
        if(!current.automaticChecksPassed() || current.teamVersion()!=team.version)conflict("当前自动条件不通过，请重新检查来源与团队");
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(reviews.approve(id,actor,row.reviewVersion,request.reason(),now)!=1 || reviews.approvePointer(row.teamId,id,team.version)!=1)conflict("已审指针或版本已变化");
        positions.approveOmissions(row.teamId,id,actor,team.version+1,now);
        reviews.approvalEvent(id,actor,row.reviewVersion+1,request.reason(),json.writeValueAsString(checks),now);
        notifications.publishRecruitmentApproval(team.captainId,row.scopeId,row.competitionRevisionId,row.teamId,id);
        var receipt=new Approval(Long.toString(id),row.reviewVersion+1,team.version+1,"APPROVED");
        teams.remember(actor,OPERATION,id,key,hash(request),json.writeValueAsString(receipt));return receipt;
    }
    private String hash(Object input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static void invalid(String message){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST",message);}
    private static void conflict(String message){throw new ApiException(HttpStatus.CONFLICT,"RECRUITMENT_APPROVAL_CONFLICT",message);}
}
