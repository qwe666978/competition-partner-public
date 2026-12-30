package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.*;
import com.competitionpartner.modules.competition.dto.CompetitionLeadDtos.*;
import com.competitionpartner.modules.competition.mapper.*;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class CompetitionLeadService {
    private final CompetitionLeadMapper leads;
    private final ModerationMapper moderation;
    private final ModerationSupport support;
    private final AccountService accounts;
    private final NotificationService notifications;
    private final ObjectMapper json=new ObjectMapper();
    public CompetitionLeadService(CompetitionLeadMapper leads,ModerationMapper moderation,ModerationSupport support,AccountService accounts,NotificationService notifications) {
        this.leads=leads; this.moderation=moderation; this.support=support; this.accounts=accounts; this.notifications=notifications;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt create(long actor,String key,Create request) {
        accounts.me(actor);
        if (leads.lockSubmitter(actor)==null) ModerationSupport.missing();
        var link=DraftLinkPolicy.parse(request.sourceUrl());
        if (link==null) invalid("请填写来源地址");
        String note=note(request.note());
        var normalized=new Create(link.url(),note);
        var replay=replay(actor,"LEAD_CREATE",0,key,normalized);
        if (replay!=null) return replay;
        var inserted=new InsertedId();
        leads.create(inserted,actor,link.url(),link.host(),note);
        leads.event(inserted.getId(),actor,"SUBMITTED",1);
        return remember(actor,"LEAD_CREATE",0,key,normalized,leads.detail(inserted.getId()));
    }
    @Transactional(readOnly=true)
    public Page list(long actor,int page,int size,boolean review) {
        if (review) support.reviewer(actor); else accounts.me(actor);
        ModerationSupport.validatePage(page,size);
        var rows=review?leads.queue(actor,size,((long)page-1)*size):leads.own(actor,size,((long)page-1)*size);
        return new Page(rows.stream().map(r -> new Item(r.id.toString(),r.sourceHost,r.status,r.version,r.createdAt,Objects.equals(r.assigneeId,actor))).toList(),
            page,size,review?leads.queueCount(actor):leads.ownCount(actor));
    }
    @Transactional(readOnly=true)
    public Detail detail(long actor,long id,boolean review) {
        if (review) support.reviewer(actor); else accounts.me(actor);
        var row=leads.detail(id);
        if (row==null || (review?(row.submitterId==actor || !Objects.equals(row.assigneeId,actor)):row.submitterId!=actor)) ModerationSupport.missing();
        return new Detail(row.id.toString(),row.sourceUrl,row.sourceHost,row.note,row.status,row.version,row.resolutionNote,
            row.resolvedAvailable?row.resolvedScopeId.toString():null,row.resolvedAvailable,row.createdAt,row.claimedAt,row.resolvedAt,leads.events(id));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt claim(long actor,long id,String key,long expectedVersion) {
        var row=reviewLock(actor,id,false);
        var replay=replay(actor,"LEAD_CLAIM",id,key,expectedVersion);
        if (replay!=null) return replay;
        expect(row,expectedVersion,"SUBMITTED");
        if (leads.claim(id,actor,expectedVersion,support.now())!=1) conflict();
        leads.event(id,actor,"CLAIMED",expectedVersion+1);
        return remember(actor,"LEAD_CLAIM",id,key,expectedVersion,leads.detail(id));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt decide(long actor,long id,String key,Decide request) {
        var row=reviewLock(actor,id,true);
        var normalized=new Decide(request.expectedVersion(),request.outcome(),request.resolvedScopeId(),note(request.resolutionNote()));
        var replay=replay(actor,"LEAD_DECIDE",id,key,normalized);
        if (replay!=null) return replay;
        expect(row,normalized.expectedVersion(),"IN_REVIEW");
        if ("RESOLVED".equals(normalized.outcome())) {
            if (normalized.resolvedScopeId()==null) invalid("关联结果需要已公开赛事编号");
            var scope=moderation.lockScope(normalized.resolvedScopeId());
            if (scope==null || moderation.publishedDetail(normalized.resolvedScopeId())==null)
                throw new ApiException(HttpStatus.CONFLICT,"LEAD_TARGET_UNAVAILABLE","只能关联当前已通过审核并公开的赛事");
        } else if (!"REJECTED".equals(normalized.outcome()) || normalized.resolvedScopeId()!=null) invalid("拒绝结果不能关联赛事");
        if (leads.decide(id,actor,row.version,normalized.outcome(),normalized.resolvedScopeId(),normalized.resolutionNote(),support.now())!=1) conflict();
        leads.event(id,actor,normalized.outcome(),row.version+1);
        notifications.publishLead(row.submitterId,id,normalized.outcome());
        return remember(actor,"LEAD_DECIDE",id,key,normalized,leads.detail(id));
    }
    private CompetitionLeadRow reviewLock(long actor,long id,boolean assigned) {
        support.reviewer(actor);
        var row=leads.lock(id);
        if (row==null || row.submitterId==actor || (row.assigneeId!=null && row.assigneeId!=actor) || (assigned && row.assigneeId==null)) ModerationSupport.missing();
        return row;
    }
    private static void expect(CompetitionLeadRow row,long version,String state) {
        if (!state.equals(row.status)) conflict();
        if (row.version!=version) throw new ApiException(HttpStatus.CONFLICT,"LEAD_VERSION_CONFLICT","线索版本已变化，请重新读取后操作");
    }
    private Receipt replay(long actor,String operation,long target,String key,Object request) {
        if (key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDEMPOTENCY_KEY","请提供合法的操作标识");
        var old=moderation.idempotency(actor,operation,target,key);
        if (old==null) return null;
        if (!old.requestHash.equals(hash(request))) throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同一操作标识不能用于不同请求");
        return json.readValue(old.responseJson,Receipt.class);
    }
    private Receipt remember(long actor,String operation,long target,String key,Object request,CompetitionLeadRow row) {
        var receipt=new Receipt(row.id.toString(),row.version,row.status);
        moderation.remember(actor,operation,target,key,hash(request),json.writeValueAsString(receipt));
        return receipt;
    }
    private String hash(Object request) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static String note(String value) { if(value==null || value.isBlank()) invalid("请填写说明"); return value.strip(); }
    private static void invalid(String message) { throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR",message); }
    private static void conflict() { throw new ApiException(HttpStatus.CONFLICT,"LEAD_STATE_CONFLICT","当前线索状态不能执行该操作，请重新读取"); }
}
