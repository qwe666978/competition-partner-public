package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.ArchiveAppealRow;
import com.competitionpartner.modules.competition.dto.ArchiveAppealDtos.*;
import com.competitionpartner.modules.competition.dto.PublicationDtos.PublicationAction;
import com.competitionpartner.modules.competition.mapper.*;
import com.competitionpartner.modules.notification.service.NotificationService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class ArchiveAppealReviewService {
    private final ArchiveAppealMapper appeals;
    private final ModerationMapper moderation;
    private final ModerationSupport support;
    private final PublicationService publications;
    private final NotificationService notifications;
    private final ObjectMapper json=new ObjectMapper();
    public ArchiveAppealReviewService(ArchiveAppealMapper appeals,ModerationMapper moderation,ModerationSupport support,PublicationService publications,NotificationService notifications){this.appeals=appeals;this.moderation=moderation;this.support=support;this.publications=publications;this.notifications=notifications;}
    @Transactional(readOnly=true)
    public AppealReviewPage queue(long actor,int page,int size){
        support.reviewer(actor);ModerationSupport.validatePage(page,size);
        return new AppealReviewPage(appeals.reviewQueue(actor,size,((long)page-1)*size).stream().map(r -> new AppealReviewItem(r.id.toString(),Long.toString(r.scopeId),r.archiveVersion,r.createdAt,current(r))).toList(),page,size,appeals.reviewCount(actor));
    }
    @Transactional(readOnly=true)
    public AppealReviewDetail detail(long actor,long id){support.reviewer(actor);var r=appeals.review(actor,id);if(r==null)ModerationSupport.missing();return detail(r);}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public AppealDecisionReceipt decide(long actor,long id,String key,AppealDecisionRequest input){
        support.reviewer(actor);Long scopeId=appeals.appealScope(id);if(scopeId==null)ModerationSupport.missing();
        var scope=moderation.lockScope(scopeId);var row=appeals.lockReview(actor,id);if(scope==null || row==null)ModerationSupport.missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDEMPOTENCY_KEY","请提供合法操作标识");
        var request=new AppealDecisionRequest(input.expectedArchiveVersion(),input.expectedPublicationVersion(),input.decision(),input.reason().strip());
        if(request.reason().isBlank() || !Set.of("SUPPORTED","REJECTED","CLOSED_CHANGED").contains(request.decision()))throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","请选择处理结果并填写理由");
        String hash=hash(request);var previous=moderation.idempotency(actor,"ARCHIVE_APPEAL_DECIDE",id,key);
        if(previous!=null){if(!hash.equals(previous.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同一操作标识不能用于不同请求");return json.readValue(previous.responseJson,AppealDecisionReceipt.class);}
        if(!"PENDING".equals(row.state) || row.archiveVersion!=request.expectedArchiveVersion() || scope.publicationVersion!=request.expectedPublicationVersion())conflict();
        boolean active=current(row);
        if(active && "CLOSED_CHANGED".equals(request.decision()))conflict();
        if(!active && !"CLOSED_CHANGED".equals(request.decision()))conflict();
        String status=scope.publicationStatus;long version=scope.publicationVersion;
        if("SUPPORTED".equals(request.decision())){
            var revision=support.current(scope);
            var released=publications.change(actor,scopeId,"RELEASED","appeal-release-"+hash(List.of(actor,id,key)),new PublicationAction(scope.publicationVersion,scope.currentRevisionId,revision.version,request.reason()));
            status=released.publicationStatus();version=released.publicationVersion();
        }
        if(appeals.decide(id,request.decision(),request.reason(),actor,support.now())!=1)conflict();
        Long revision=appeals.archivedRevision(scopeId,row.archiveVersion);if(revision==null)ModerationSupport.missing();
        notifications.publishArchiveAppealResult(row.applicantId,scopeId,revision,id,request.decision(),request.reason());
        var result=new AppealDecisionReceipt(Long.toString(id),request.decision(),status,version);
        moderation.remember(actor,"ARCHIVE_APPEAL_DECIDE",id,key,hash,json.writeValueAsString(result));return result;
    }
    private static boolean current(ArchiveAppealRow r){return "ARCHIVED".equals(r.publicationStatus) && r.publicationVersion==r.archiveVersion;}
    private static AppealReviewDetail detail(ArchiveAppealRow r){return new AppealReviewDetail(new ArchiveAppealItem(r.id.toString(),r.archiveVersion,r.reason,r.state,r.createdAt,r.decisionReason,r.decidedAt),Long.toString(r.scopeId),r.archiveReason,r.publicationStatus,r.publicationVersion,current(r));}
    private String hash(Object value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static void conflict(){throw new ApiException(HttpStatus.CONFLICT,"APPEAL_REVIEW_CONFLICT","申诉或归档状态已变化，请重新读取");}
}
