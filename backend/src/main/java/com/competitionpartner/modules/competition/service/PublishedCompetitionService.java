package com.competitionpartner.modules.competition.service;

import com.competitionpartner.modules.competition.dto.ModerationDtos.*;
import com.competitionpartner.modules.competition.dto.DiscoveryDtos.Search;
import com.competitionpartner.modules.competition.domain.CompetitionDraftRow;
import com.competitionpartner.modules.competition.mapper.DiscoveryMapper;
import com.competitionpartner.modules.competition.mapper.ModerationMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.competitionpartner.common.ApiException;
import org.springframework.http.HttpStatus;

@Service
public class PublishedCompetitionService {
    private final ModerationMapper mapper;
    private final DiscoveryMapper discovery;
    private final CompetitionSearch search;
    private final OutboundLinkService links;
    private final Clock clock;
    public PublishedCompetitionService(ModerationMapper mapper,DiscoveryMapper discovery,CompetitionSearch search,OutboundLinkService links,Clock clock) {
        this.mapper=mapper; this.discovery=discovery; this.search=search; this.links=links; this.clock=clock;
    }
    @Transactional(readOnly=true)
    public PublicPage list(int page,int size) {
        return list(page,size,new Search(null,null,null,null,null,null,null,null,null,null,null));
    }
    @Transactional(readOnly=true)
    public PublicPage list(int page,int size,Search request) {
        ModerationSupport.validatePage(page,size);
        Instant now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var filter=search.validate(request);
        var items=discovery.list(filter,now,size,((long)page-1)*size).stream().map(r -> item(r,now)).toList();
        return new PublicPage(items,page,size,discovery.count(filter,now),now);
    }
    @Transactional(readOnly=true)
    public PublicDetail detail(long id) {
        Instant now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var row=mapper.publishedDetail(id);
        if (row==null) {
            String state=mapper.publicUnavailableStatus(id);
            if ("SUSPENDED".equals(state)) throw new ApiException(HttpStatus.NOT_FOUND,"COMPETITION_SUSPENDED","赛事信息正在复核，暂时停止公开展示");
            if ("ARCHIVED".equals(state)) throw new ApiException(HttpStatus.NOT_FOUND,"COMPETITION_ARCHIVED","赛事已归档，停止公开展示");
            ModerationSupport.missing();
        }
        var identity=new PublicIdentity(row.seriesName,row.organizer,row.editionCode,row.editionName,row.scopeCode,row.scopeName);
        return new PublicDetail(row.id.toString(),row.revisionId.toString(),row.revisionNo,identity,
            CompetitionDraftService.content(row),row.announcementHost,row.registrationHost,row.sourceVerifiedAt,CompetitionSearch.status(row,now),now,
            links.summaries(id,row.revisionId),TeamCompetitionAccess.teamCreationStatus(row,now));
    }
    static PublicItem item(CompetitionDraftRow row,Instant now) {
        return new PublicItem(row.id.toString(),row.revisionId.toString(),row.revisionNo,row.title,row.categoryCode,row.seriesName,
            row.organizer,row.editionName,row.scopeName,row.registrationClosesAt,row.sourceVerifiedAt,row.registrationOpensAt,
            row.entryMode,row.locationMode,row.locationText,CompetitionSearch.status(row,now),row.eventProgress,
            TeamCompetitionAccess.teamCreationStatus(row,now));
    }
}
