package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.mapper.ModerationMapper;
import com.competitionpartner.modules.competition.domain.CompetitionDraftRow;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Competition-owned boundary: callers never query private competition tables directly. */
@Service
public class TeamCompetitionAccess {
    /** Competition-owned, read-only SQL relation for cross-scope discovery; no private columns. */
    public static final String PUBLIC_RECRUITMENT_SOURCES=ModerationMapper.PUBLIC_RECRUITMENT_SOURCES;
    private final ModerationMapper mapper;
    private final com.competitionpartner.modules.competition.mapper.CompetitionDraftMapper drafts;
    public TeamCompetitionAccess(ModerationMapper mapper,com.competitionpartner.modules.competition.mapper.CompetitionDraftMapper drafts){this.mapper=mapper;this.drafts=drafts;}
    @Transactional(propagation=Propagation.MANDATORY)
    public void validateRecruitmentCategory(String code) {
        if(code!=null && drafts.enabledCategory(code)!=1)
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请选择启用的赛事分类");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void lock(long scope){if(mapper.lockScope(scope)==null)ModerationSupport.missing();}
    public record Rules(long revision,int minimum,int maximum,Instant closesAt,String categoryCode) {}
    public record ReviewSource(long revisionId,Instant endsAt) {}
    /** Historical bound approval is sufficient; publication/registration is not review eligibility. */
    @Transactional(propagation=Propagation.MANDATORY)
    public ReviewSource reviewSource(long scope,long revision) { return mapper.reviewSource(scope,revision); }
    public record Inspection(Rules rules,String problem) {}
    public record MigrationSource(String revisionId,String entryMode,Integer minMembers,Integer maxMembers,
        Instant registrationClosesAt,String registrationSuspension,String eventProgress) {}
    /** Only the current public approved source may be compared; never expose private pending content. */
    @Transactional(propagation=Propagation.MANDATORY)
    public MigrationSource migrationSource(long scope) {
        var row=mapper.publishedDetail(scope);
        return row==null?null:new MigrationSource(Long.toString(row.revisionId),row.entryMode,row.minMembers,row.maxMembers,
            row.registrationClosesAt,row.registrationSuspension,row.eventProgress);
    }
    /** Public recruitment readers use current rules without revealing private source state. */
    @Transactional(propagation=Propagation.MANDATORY)
    public Rules publicRecruitmentRules(long scope,Instant now) {
        var row=mapper.publishedDetail(scope);
        return row!=null && recruitable(row,now) ? new Rules(row.revisionId,row.minMembers,row.maxMembers,row.registrationClosesAt,row.categoryCode) : null;
    }
    /** Convert expected business unavailability before it crosses the transactional proxy. */
    @Transactional(propagation=Propagation.MANDATORY)
    public Inspection inspectCreation(long scope,long revision,Instant now) {
        try {return new Inspection(requireCreation(scope,revision,now),null);}
        catch(ApiException cause) {
            if(cause.status()==HttpStatus.NOT_FOUND)return new Inspection(null,"SOURCE_NOT_PUBLIC");
            if(cause.status()==HttpStatus.CONFLICT)return new Inspection(null,"SOURCE_RULES_CHANGED_OR_CLOSED");
            throw cause;
        }
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public Rules requireCreation(long scope,long expectedRevision,Instant now){
        var r=mapper.publishedDetail(scope);
        if(r==null)ModerationSupport.missing();
        if(r.revisionId!=expectedRevision || !recruitable(r,now))
            throw new ApiException(HttpStatus.CONFLICT,"TEAM_COMPETITION_UNAVAILABLE","赛事版本、团队规则或截止状态不允许创建，请重新核对");
        return new Rules(r.revisionId,r.minMembers,r.maxMembers,r.registrationClosesAt,r.categoryCode);
    }
    private static boolean recruitable(CompetitionDraftRow row,Instant now) {
        return "AVAILABLE".equals(teamCreationStatus(row,now));
    }

    // Public event rules only. Creating a team still requires the transactional
    // account, membership, revision and capacity checks.
    static String teamCreationStatus(CompetitionDraftRow row,Instant now) {
        if (!"TEAM".equals(row.entryMode)) return "INDIVIDUAL";
        if ("CANCELLED".equals(row.eventProgress)) return "CANCELLED";
        if ("ENDED".equals(row.eventProgress)) return "ENDED";
        if ("SUSPENDED".equals(row.registrationSuspension)) return "SUSPENDED";
        if (row.registrationClosesAt==null) return "MISSING_DEADLINE";
        if (!row.registrationClosesAt.isAfter(now)) return "CLOSED";
        if (row.minMembers==null || row.maxMembers==null) return "MISSING_LIMITS";
        return "AVAILABLE";
    }
}
