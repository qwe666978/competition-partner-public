package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.*;
import com.competitionpartner.modules.competition.dto.ModerationDtos.*;
import com.competitionpartner.modules.competition.mapper.*;
import com.competitionpartner.modules.notification.service.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class CompetitionSubmissionService {
    private final ModerationMapper mapper;
    private final CompetitionDraftMapper drafts;
    private final ModerationSupport support;
    private final NotificationService notifications;
    private final SubmissionValidation validation;
    public CompetitionSubmissionService(ModerationMapper mapper,CompetitionDraftMapper drafts,ModerationSupport support,NotificationService notifications,SubmissionValidation validation) {
        this.mapper=mapper; this.drafts=drafts; this.support=support; this.notifications=notifications; this.validation=validation;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ActionResult submit(long actor,long scopeId,String key,VersionRequest request) {
        var scope=support.ownScope(actor,scopeId);
        ModerationSupport.requireNotArchived(scope);
        var replay=support.replay(actor,"COMPETITION_SUBMIT",scopeId,key,request);
        if (replay!=null) return replay;
        var row=support.current(scope);
        support.expect(row,request.expectedVersion(),"DRAFT");
        validation.complete(row);
        if (mapper.submit(row.revisionId,row.version,support.now())!=1) ModerationSupport.stateConflict();
        mapper.createTask(row.revisionId,scopeId);
        mapper.suspend(scopeId);
        mapper.event(scopeId,row.revisionId,actor,"SUBMITTED",null,null);
        notifications.publish(actor,scopeId,row.revisionId,"SUBMITTED");
        return support.remember(actor,"COMPETITION_SUBMIT",scopeId,key,request,mapper.revision(row.revisionId));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ActionResult withdraw(long actor,long scopeId,String key,VersionRequest request) {
        var scope=support.ownScope(actor,scopeId);
        var replay=support.replay(actor,"COMPETITION_WITHDRAW",scopeId,key,request);
        if (replay!=null) return replay;
        var row=support.current(scope);
        support.expect(row,request.expectedVersion(),"PENDING");
        if (mapper.decide(row.revisionId,row.version,"WITHDRAWN",null,null)!=1) ModerationSupport.stateConflict();
        if (mapper.finishTask(row.revisionId,"CANCELLED",support.now())!=1) ModerationSupport.stateConflict();
        mapper.suspend(scopeId);
        mapper.event(scopeId,row.revisionId,actor,"WITHDRAWN",null,null);
        notifications.publish(actor,scopeId,row.revisionId,"WITHDRAWN");
        return support.remember(actor,"COMPETITION_WITHDRAW",scopeId,key,request,mapper.revision(row.revisionId));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ActionResult newRevision(long actor,long scopeId,String key,VersionRequest request) {
        var scope=support.ownScope(actor,scopeId);
        var replay=support.replay(actor,"COMPETITION_REVISION",scopeId,key,request);
        if (replay!=null) return replay;
        var row=support.current(scope);
        if (!java.util.Set.of("APPROVED","REJECTED","WITHDRAWN").contains(row.reviewStatus)) ModerationSupport.stateConflict();
        if (row.version!=request.expectedVersion())
            throw new ApiException(HttpStatus.CONFLICT,"DRAFT_VERSION_CONFLICT","内容版本已变化，请重新读取");
        var inserted=new InsertedId();
        mapper.cloneRevision(inserted,row.revisionId);
        mapper.cloneLinks(row.revisionId,inserted.getId());
        drafts.setCurrent(scopeId,inserted.getId());
        mapper.event(scopeId,inserted.getId(),actor,"REVISION_CREATED",null,null);
        return support.remember(actor,"COMPETITION_REVISION",scopeId,key,request,mapper.revision(inserted.getId()));
    }
}
