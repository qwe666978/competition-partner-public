package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.dto.PublicationDtos.*;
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
public class PublicationService {
    private final PublicationMapper publication;
    private final ModerationMapper moderation;
    private final ModerationSupport support;
    private final NotificationService notifications;
    private final CompetitionDraftService drafts;
    private final ObjectMapper json=new ObjectMapper();
    public PublicationService(PublicationMapper publication,ModerationMapper moderation,ModerationSupport support,NotificationService notifications,CompetitionDraftService drafts) {
        this.publication=publication;this.moderation=moderation;this.support=support;this.notifications=notifications;
        this.drafts=drafts;
    }
    @Transactional(readOnly=true)
    public PublicationHistoryPage ownerHistory(long actor,long id,int page,int size) {
        drafts.read(actor,id); // Reuse the owner's account/object check; admin role is not an override.
        ModerationSupport.validatePage(page,size);
        return new PublicationHistoryPage(publication.history(id,size,((long)page-1)*size),page,size,publication.historyCount(id));
    }
    @Transactional(readOnly=true)
    public PublicationPage list(long actor,int page,int size) {
        support.reviewer(actor);ModerationSupport.validatePage(page,size);
        return new PublicationPage(publication.list(actor,size,((long)page-1)*size).stream().map(r -> new PublicationItem(r.id.toString(),r.title,r.publicationStatus,r.publicationVersion)).toList(),page,size,publication.count(actor));
    }
    @Transactional(readOnly=true)
    public PublicationDetail detail(long actor,long id) {
        support.reviewer(actor);var row=publication.row(actor,id);if(row==null) ModerationSupport.missing();
        var current=support.current(row);
        return new PublicationDetail(row.id.toString(),row.title,row.publicationStatus,row.publicationVersion,row.currentRevisionId.toString(),current.version,publication.events(id));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public PublicationReceipt change(long actor,long id,String action,String key,PublicationAction input) {
        support.reviewer(actor);
        var scope=moderation.lockScope(id);
        if(scope==null || scope.ownerUserId==actor || scope.approvedRevisionId==null) ModerationSupport.missing();
        if(input.reason().isBlank()) invalid("请填写处理理由");
        var request=new PublicationAction(input.expectedPublicationVersion(),input.expectedRevisionId(),input.expectedContentVersion(),input.reason().strip());
        String operation="PUBLICATION_"+action;
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}")) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDEMPOTENCY_KEY","请提供合法的操作标识");
        var previous=moderation.idempotency(actor,operation,id,key);
        if(previous!=null) {
            if(!previous.requestHash.equals(hash(request))) throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同一操作标识不能用于不同请求");
            return json.readValue(previous.responseJson,PublicationReceipt.class);
        }
        if(scope.publicationVersion!=request.expectedPublicationVersion()) conflict("公开管理版本已变化，请重新读取");
        boolean archive="ARCHIVED".equals(action);
        if(!archive && !"RELEASED".equals(action)) invalid("操作不正确");
        if(archive?!Set.of("PUBLISHED","SUSPENDED").contains(scope.publicationStatus):!"ARCHIVED".equals(scope.publicationStatus)) conflict("当前公开状态不能执行该操作");
        var current=support.current(scope);
        if(current.revisionId!=request.expectedRevisionId().longValue() || current.version!=request.expectedContentVersion()) conflict("内容版本已变化，请重新读取");
        if("PENDING".equals(current.reviewStatus)) {
            if(moderation.decide(current.revisionId,current.version,"WITHDRAWN","归档管理结束本次审核："+request.reason(),null)!=1) conflict("审核状态已变化");
            if(moderation.finishTask(current.revisionId,"CANCELLED",support.now())!=1) conflict("审核任务已变化");
            moderation.event(id,current.revisionId,actor,"WITHDRAWN","归档结束本次审核",null);
        }
        String target=archive?"ARCHIVED":"SUSPENDED";
        if(publication.change(id,scope.publicationVersion,target)!=1) conflict("公开管理版本已变化");
        long next=scope.publicationVersion+1;
        publication.event(id,current.revisionId,actor,action,scope.publicationStatus,target,next,request.reason());
        notifications.publishPublication(scope.ownerUserId,id,current.revisionId,next,archive,request.reason());
        var result=new PublicationReceipt(Long.toString(id),next,target);
        moderation.remember(actor,operation,id,key,hash(request),json.writeValueAsString(result));
        return result;
    }
    private String hash(Object value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static void invalid(String message){throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR",message);}
    private static void conflict(String message){throw new ApiException(HttpStatus.CONFLICT,"PUBLICATION_CONFLICT",message);}
}
