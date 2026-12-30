package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.CompetitionDraftRow;
import com.competitionpartner.modules.competition.dto.CompetitionDraftDtos.Identity;
import com.competitionpartner.modules.competition.mapper.CompetitionDraftMapper;
import java.time.Clock;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** A saved draft is incomplete by design; submission and approval recheck the current rules. */
@Component
public final class SubmissionValidation {
    private final CompetitionDraftMapper drafts;
    private final Clock clock;
    public SubmissionValidation(CompetitionDraftMapper drafts,Clock clock) { this.drafts=drafts; this.clock=clock; }

    public void complete(CompetitionDraftRow row) {
        if (blank(row.title) || blank(row.summary) || blank(row.eligibilityText) || blank(row.announcementUrl)
            || "UNKNOWN".equals(row.entryMode) || "UNKNOWN".equals(row.locationMode)
            || (Set.of("OFFLINE","HYBRID").contains(row.locationMode) && blank(row.locationText)))
            throw new ApiException(HttpStatus.BAD_REQUEST,"SUBMISSION_INCOMPLETE","请补齐简介、资格、官方公告、参赛和举办方式；线下举办需地点说明");
        CompetitionDraftValidation.identity(new Identity(row.seriesName,row.organizer,row.editionCode,
            row.editionName,row.scopeCode,row.scopeName));
        CompetitionDraftValidation.content(CompetitionDraftService.content(row),clock);
        if (drafts.enabledCategory(row.categoryCode)!=1) CompetitionDraftValidation.invalid("请选择有效竞赛分类");
        DraftLinkPolicy.parse(row.announcementUrl);
        DraftLinkPolicy.parse(row.registrationUrl);
    }

    private static boolean blank(String value) { return value==null || value.isBlank(); }
}
