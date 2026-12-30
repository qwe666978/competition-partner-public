package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.RecruitmentReviewDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class RecruitmentRejectionService {
    private static final String OPERATION="TEAM_RECRUITMENT_REJECT";
    private final RecruitmentReviewService access;
    private final RecruitmentReviewMapper reviews;
    private final TeamMapper teams;
    private final RecruitmentMapper drafts;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();

    public RecruitmentRejectionService(RecruitmentReviewService access,RecruitmentReviewMapper reviews,
            TeamMapper teams,RecruitmentMapper drafts,NotificationService notifications,Clock clock) {
        this.access=access;this.reviews=reviews;this.teams=teams;this.drafts=drafts;
        this.notifications=notifications;this.clock=clock;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Rejection reject(long actor,long id,String key,Reject input) {
        var context=access.lockForReview(actor,id);
        var row=context.submission();var team=context.team();
        if(!Objects.equals(row.claimedBy,actor)) missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}")) invalid("请提供合法操作标识");
        var request=new Reject(input.expectedVersion(),input.reason().strip());
        if(request.reason().isBlank()) invalid("请填写驳回理由");
        var previous=teams.replay(actor,OPERATION,id,key);
        if(previous!=null) {
            if(!hash(request).equals(previous.requestHash))
                throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同键不能用于不同请求");
            return json.readValue(previous.responseJson,Rejection.class);
        }
        if(!"ACTIVE".equals(team.lifecycle) || !"PENDING".equals(row.state)
            || row.reviewVersion!=request.expectedVersion()) conflict();
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(reviews.reject(id,actor,row.reviewVersion,request.reason(),now)!=1
            || drafts.version(row.teamId,team.version)!=1) conflict();
        long version=row.reviewVersion+1;
        reviews.rejectionEvent(id,actor,version,request.reason(),now);
        notifications.publishRecruitmentRejection(team.captainId,row.scopeId,row.competitionRevisionId,row.teamId,id);
        var receipt=new Rejection(Long.toString(id),version,"REJECTED");
        teams.remember(actor,OPERATION,id,key,hash(request),json.writeValueAsString(receipt));
        return receipt;
    }

    private String hash(Object input) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static void invalid(String message){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST",message);}
    private static void missing(){throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可处理的招募任务");}
    private static void conflict(){throw new ApiException(HttpStatus.CONFLICT,"RECRUITMENT_REVIEW_CONFLICT","任务状态或审核版本已变化，请重新读取");}
}
