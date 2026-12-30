package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.*;
import com.competitionpartner.modules.competition.dto.CompetitionDraftDtos.*;
import com.competitionpartner.modules.competition.mapper.CompetitionDraftMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.Clock;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service
public class CompetitionDraftService {
    private final CompetitionDraftMapper mapper;
    private final AccountService accounts;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Value("${app.esports.enabled:false}") private boolean esportsEnabled;
    public CompetitionDraftService(CompetitionDraftMapper mapper,AccountService accounts,Clock clock) {
        this.mapper=mapper; this.accounts=accounts; this.clock=clock;
    }
    public List<Category> categories() { return mapper.categories().stream().filter(c -> esportsEnabled || !"ESPORTS".equals(c.code())).toList(); }
    @Transactional(readOnly=true)
    public Page list(long owner,int page,int size) {
        accounts.me(owner);
        if (page<1 || size<1 || size>50) CompetitionDraftValidation.invalid("页码须从1开始，每页1至50条");
        var rows=mapper.list(owner,size,((long)page-1)*size);
        var items=rows.stream().map(r -> new Summary(r.id.toString(),r.version,r.title,r.seriesName,r.editionName,
            r.scopeName,r.categoryCode,r.reviewStatus,r.publicationStatus,r.updatedAt,r.revisionId.toString(),r.revisionNo)).toList();
        return new Page(items,page,size,mapper.count(owner));
    }
    @Transactional(readOnly=true)
    public Draft read(long owner,long id) {
        accounts.me(owner);
        return response(own(owner,id));
    }
    @Transactional
    public Draft create(long owner,CreateRequest request) {
        accounts.me(owner);
        var identity=CompetitionDraftValidation.identity(request.identity());
        var content=cleanContent(request.content());
        var announcement=DraftLinkPolicy.parse(content.announcementUrl());
        var registration=DraftLinkPolicy.parse(content.registrationUrl());

        // Lock order is always series -> event -> new scope/revision. Upsert plus current read handles RR races.
        mapper.ensureSeries(owner,identity);
        long series=mapper.lockSeries(owner,identity);
        mapper.ensureEvent(series,owner,identity);
        var event=mapper.lockEvent(series,identity.editionCode());
        if (!event.editionName().equals(identity.editionName()))
            throw new ApiException(HttpStatus.CONFLICT,"EVENT_IDENTITY_CONFLICT","该届次代码已有不同名称，请核对系列和届次");
        var scopeKey=new InsertedId();
        try { mapper.insertScope(scopeKey,event.id(),owner,identity); }
        catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT,"DRAFT_ALREADY_EXISTS","该系列届次赛道已有草稿，请从我的草稿中打开");
        }
        var revisionKey=new InsertedId();
        mapper.insertRevision(revisionKey,scopeKey.getId(),owner,content);
        mapper.setCurrent(scopeKey.getId(),revisionKey.getId());
        writeLinks(revisionKey.getId(),announcement,registration);
        // Parent rows might have committed after an earlier RR snapshot; build the new result from a current read.
        return response(mapper.ownCurrent(owner,scopeKey.getId()));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Draft update(long owner,long id,UpdateRequest request) {
        accounts.me(owner);
        if (mapper.lockOwnScope(owner,id)==null) throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到该草稿");
        var row=own(owner,id);
        if (!"DRAFT".equals(row.reviewStatus)) notEditable();
        var content=cleanContent(request.content());
        var announcement=DraftLinkPolicy.parse(content.announcementUrl());
        var registration=DraftLinkPolicy.parse(content.registrationUrl());
        if (mapper.update(row.revisionId,owner,request.expectedVersion(),content)!=1) {
            if (!"DRAFT".equals(mapper.lockReviewStatus(row.revisionId,owner))) notEditable();
            throw new ApiException(HttpStatus.CONFLICT,"DRAFT_VERSION_CONFLICT","草稿已更新，请保留输入并重新读取最新版本");
        }
        mapper.deleteLinks(row.revisionId);
        writeLinks(row.revisionId,announcement,registration);
        return response(own(owner,id));
    }
    private Content cleanContent(Content input) {
        Content content=CompetitionDraftValidation.content(input,clock);
        if (mapper.enabledCategory(content.categoryCode())!=1) CompetitionDraftValidation.invalid("请选择有效竞赛分类");
        return content;
    }
    private CompetitionDraftRow own(long owner,long id) {
        var row=mapper.own(owner,id);
        if (row==null) throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到该草稿");
        return row;
    }
    private void writeLinks(long revision,DraftLinkPolicy.Link announcement,DraftLinkPolicy.Link registration) {
        if (announcement!=null) mapper.insertLink(revision,"ANNOUNCEMENT",announcement.url(),announcement.host());
        if (registration!=null) mapper.insertLink(revision,"REGISTRATION",registration.url(),registration.host());
    }
    private static void notEditable() { throw new ApiException(HttpStatus.CONFLICT,"DRAFT_NOT_EDITABLE","当前内容不是可编辑草稿"); }
    public static Draft response(CompetitionDraftRow r) {
        var identity=new IdentityResponse(r.seriesId.toString(),r.eventId.toString(),r.seriesName,r.organizer,
            r.editionCode,r.editionName,r.scopeCode,r.scopeName);
        return new Draft(r.id.toString(),r.version,r.reviewStatus,r.publicationStatus,identity,content(r),
            r.announcementHost,r.registrationHost,"APPROVED".equals(r.reviewStatus)?r.sourceVerifiedAt:null,r.updatedAt,
            r.revisionId.toString(),r.revisionNo,r.reviewNote,r.submittedAt);
    }
    public static Content content(CompetitionDraftRow r) {
        return new Content(r.title,r.categoryCode,r.summary,r.eligibilityText,r.entryMode,r.minMembers,r.maxMembers,
            r.locationMode,r.locationText,r.registrationOpensAt,r.registrationClosesAt,r.startsAt,r.endsAt,r.timeZone,
            r.announcementUrl,r.registrationUrl,r.sourceObservedAt,r.registrationSuspension,r.eventProgress);
    }
}
