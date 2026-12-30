package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.InsertedId;
import com.competitionpartner.modules.competition.dto.ArchiveAppealDtos.*;
import com.competitionpartner.modules.competition.mapper.*;
import com.competitionpartner.modules.notification.service.NotificationService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class ArchiveAppealService {
    private final ArchiveAppealMapper appeals;
    private final ModerationMapper moderation;
    private final ModerationSupport support;
    private final CompetitionDraftService drafts;
    private final NotificationService notifications;
    private final ObjectMapper json=new ObjectMapper();
    public ArchiveAppealService(ArchiveAppealMapper appeals,ModerationMapper moderation,ModerationSupport support,CompetitionDraftService drafts,NotificationService notifications) {
        this.appeals=appeals;this.moderation=moderation;this.support=support;this.drafts=drafts;this.notifications=notifications;
    }
    @Transactional(readOnly=true)
    public ArchiveAppealPage list(long actor,long id,int page,int size) {
        drafts.read(actor,id);ModerationSupport.validatePage(page,size);
        var scope=appeals.ownState(actor,id);if(scope==null) ModerationSupport.missing();
        boolean eligible="ARCHIVED".equals(scope.publicationStatus) && appeals.archivedRevision(id,scope.publicationVersion)!=null && appeals.pending(id,scope.publicationVersion)==0;
        var items=appeals.list(actor,id,size,((long)page-1)*size).stream().map(r -> new ArchiveAppealItem(r.id.toString(),r.archiveVersion,r.reason,r.state,r.createdAt,r.decisionReason,r.decidedAt)).toList();
        return new ArchiveAppealPage(items,page,size,appeals.count(actor,id),scope.publicationStatus,scope.publicationVersion,eligible);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ArchiveAppealReceipt submit(long actor,long id,String key,ArchiveAppealRequest input) {
        var scope=support.ownScope(actor,id); // Same scope lock as archive/release; serialize every submission entrance.
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}")) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDEMPOTENCY_KEY","请提供合法操作标识");
        var request=new ArchiveAppealRequest(input.archiveVersion(),input.reason().strip());
        if(request.reason().isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","请填写申诉说明");
        String hash=hash(request);
        var previous=moderation.idempotency(actor,"ARCHIVE_APPEAL_SUBMIT",id,key);
        if(previous!=null) {
            if(!hash.equals(previous.requestHash)) throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同一操作标识不能用于不同请求");
            return json.readValue(previous.responseJson,ArchiveAppealReceipt.class);
        }
        Long revision=appeals.archivedRevision(id,request.archiveVersion());
        if(!"ARCHIVED".equals(scope.publicationStatus) || scope.publicationVersion!=request.archiveVersion() || revision==null || appeals.pending(id,request.archiveVersion())>0)
            throw new ApiException(HttpStatus.CONFLICT,"ARCHIVE_APPEAL_CONFLICT","归档记录或待处理申诉已变化，请重新读取");
        if(request.reason().equals(appeals.latestReason(id,request.archiveVersion())))
            throw new ApiException(HttpStatus.CONFLICT,"APPEAL_SUPPLEMENT_REQUIRED","再次申诉请提供补充说明");
        var inserted=new InsertedId();appeals.insert(inserted,actor,id,request.archiveVersion(),request.reason());
        notifications.publishArchiveAppeal(actor,id,revision,inserted.getId());
        var result=new ArchiveAppealReceipt(inserted.getId().toString(),request.archiveVersion(),"PENDING");
        moderation.remember(actor,"ARCHIVE_APPEAL_SUBMIT",id,key,hash,json.writeValueAsString(result));
        return result;
    }
    private String hash(Object request) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
