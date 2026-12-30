package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.*;
import com.competitionpartner.modules.competition.dto.ModerationDtos.*;
import com.competitionpartner.modules.competition.mapper.ModerationMapper;
import com.competitionpartner.modules.notification.service.NotificationService;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class CompetitionReviewService {
    private final ModerationMapper mapper;
    private final ModerationSupport support;
    private final NotificationService notifications;
    private final SubmissionValidation validation;
    public CompetitionReviewService(ModerationMapper mapper,ModerationSupport support,NotificationService notifications,SubmissionValidation validation) {
        this.mapper=mapper; this.support=support; this.notifications=notifications; this.validation=validation;
    }
    @Transactional(readOnly=true)
    public QueuePage queue(long actor,int page,int size) {
        support.reviewer(actor); ModerationSupport.validatePage(page,size);
        var items=mapper.queue(actor,size,((long)page-1)*size).stream().map(r -> new QueueItem(r.revisionId.toString(),
            r.id.toString(),r.revisionNo,r.version,r.title,r.categoryCode,r.submittedAt,Objects.equals(r.assigneeUserId,actor))).toList();
        return new QueuePage(items,page,size,mapper.queueCount(actor));
    }
    @Transactional(readOnly=true)
    public ReviewDetail detail(long actor,long revisionId) {
        support.reviewer(actor);
        var row=mapper.revision(revisionId);
        var task=mapper.task(revisionId);
        if (row==null || row.ownerUserId==actor || task==null || !Objects.equals(task.assigneeUserId,actor)) ModerationSupport.missing();
        return new ReviewDetail(CompetitionDraftService.response(row),true,mapper.events(revisionId));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ActionResult claim(long actor,long revisionId,String key,VersionRequest request) {
        var scope=support.reviewScope(actor,revisionId);
        ModerationSupport.requireNotArchived(scope);
        var task=mapper.task(revisionId);
        if (task==null) ModerationSupport.missing();
        if (task.assigneeUserId!=null && task.assigneeUserId!=actor) alreadyAssigned();
        var replay=support.replay(actor,"COMPETITION_CLAIM",revisionId,key,request);
        if (replay!=null) return replay;
        support.requireCurrent(scope,revisionId);
        var row=mapper.revision(revisionId);
        support.expect(row,request.expectedVersion(),"PENDING");
        if (!"PENDING".equals(task.state)) ModerationSupport.stateConflict();
        if (task.assigneeUserId==null) {
            if (mapper.claim(revisionId,actor,support.now())!=1) alreadyAssigned();
            mapper.event(row.id,revisionId,actor,"CLAIMED",null,null);
            notifications.publish(actor,row.id,revisionId,"ASSIGNED");
        }
        return support.remember(actor,"COMPETITION_CLAIM",revisionId,key,request,mapper.revision(revisionId));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ActionResult approve(long actor,long revisionId,String key,ApproveRequest request) {
        var scope=support.reviewScope(actor,revisionId);
        ModerationSupport.requireNotArchived(scope);
        assigned(actor,revisionId);
        var replay=support.replay(actor,"COMPETITION_APPROVE",revisionId,key,request);
        if (replay!=null) return replay;
        support.requireCurrent(scope,revisionId);
        var row=mapper.revision(revisionId);
        support.expect(row,request.expectedVersion(),"PENDING");
        ensureChecks(request.checks());
        validation.complete(row);
        String hash=support.identityHash(row);
        mapper.reserveIdentity(hash,row.id);
        if (!Objects.equals(mapper.identityOwner(hash),row.id))
            throw new ApiException(HttpStatus.CONFLICT,"COMPETITION_DUPLICATE","同系列届次赛道已有审核记录，请核对重复投稿");
        if (mapper.decide(revisionId,row.version,"APPROVED",null,support.now())!=1) ModerationSupport.stateConflict();
        if (mapper.finishTask(revisionId,"DONE",support.now())!=1) ModerationSupport.stateConflict();
        mapper.publish(row.id,revisionId);
        mapper.event(row.id,revisionId,actor,"APPROVED",null,support.encoded(request.checks()));
        notifications.publish(row.ownerUserId,row.id,revisionId,"APPROVED");
        return support.remember(actor,"COMPETITION_APPROVE",revisionId,key,request,mapper.revision(revisionId));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ActionResult reject(long actor,long revisionId,String key,RejectRequest request) {
        var scope=support.reviewScope(actor,revisionId);
        ModerationSupport.requireNotArchived(scope);
        assigned(actor,revisionId);
        var normalized=new RejectRequest(request.expectedVersion(),request.reason().strip());
        var replay=support.replay(actor,"COMPETITION_REJECT",revisionId,key,normalized);
        if (replay!=null) return replay;
        support.requireCurrent(scope,revisionId);
        var row=mapper.revision(revisionId);
        support.expect(row,request.expectedVersion(),"PENDING");
        if (normalized.reason().isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","请填写驳回理由");
        if (mapper.decide(revisionId,row.version,"REJECTED",normalized.reason(),null)!=1) ModerationSupport.stateConflict();
        if (mapper.finishTask(revisionId,"DONE",support.now())!=1) ModerationSupport.stateConflict();
        mapper.suspend(row.id);
        mapper.event(row.id,revisionId,actor,"REJECTED",normalized.reason(),null);
        notifications.publish(row.ownerUserId,row.id,revisionId,"REJECTED");
        return support.remember(actor,"COMPETITION_REJECT",revisionId,key,normalized,mapper.revision(revisionId));
    }
    private void assigned(long actor,long revision) {
        var task=mapper.task(revision);
        if (task==null || !Objects.equals(task.assigneeUserId,actor)) ModerationSupport.missing();
    }
    private static void ensureChecks(Checks checks) {
        if (checks==null || !Boolean.TRUE.equals(checks.sourceChecked()) || !Boolean.TRUE.equals(checks.eligibilityChecked())
            || !Boolean.TRUE.equals(checks.rulesAndDatesChecked()) || !Boolean.TRUE.equals(checks.domainsChecked())
            || !Boolean.TRUE.equals(checks.duplicatesChecked()))
            throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","请逐项完成人工核对");
    }
    private static void alreadyAssigned() { throw new ApiException(HttpStatus.CONFLICT,"REVIEW_ALREADY_ASSIGNED","该任务已由其他审核员领取"); }
}
