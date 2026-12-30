package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.common.features.EsportsAvailability;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.matching.mapper.MatchingPreparationMapper;
import com.competitionpartner.modules.team.mapper.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Trusted current-captain boundary, shared by later candidate scoring. Not a client-supplied role check. */
@Service
public class CaptainRecommendationAccess {
    private final MatchingPreparationMapper facts;
    private final PublicRecruitmentMapper publicTeams;
    private final RecruitmentSubmissionMapper submissions;
    private final TeamCompetitionAccess competitions;
    private final EsportsAvailability esports;
    private final Clock clock;
    public CaptainRecommendationAccess(MatchingPreparationMapper facts,PublicRecruitmentMapper publicTeams,
            RecruitmentSubmissionMapper submissions,TeamCompetitionAccess competitions,EsportsAvailability esports,Clock clock) {
        this.facts=facts;this.publicTeams=publicTeams;this.submissions=submissions;
        this.competitions=competitions;this.esports=esports;this.clock=clock;
    }
    /** Internal context: never serialize source/submission/member identifiers directly to HTTP. */
    public record Context(long teamId,long scopeId,long submissionId,long recruitmentVersion,long positionId,
                          String positionCode,String categoryCode,Instant evaluatedAt) {}
    @Transactional(propagation=Propagation.MANDATORY)
    public Context require(long actor,long team,long expectedVersion,String code) {
        var account=facts.account(actor);
        if(account==null || !"ACTIVE".equals(account.status()))
            throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(!"ADULT".equals(account.ageBand()))
            throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","候选发现仅面向有效成年账号");
        var owner=facts.team(team);
        if(owner==null || owner.captainId()!=actor)throw missing();
        var scope=publicTeams.scope(team);if(scope==null)throw missing();
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var rules=competitions.publicRecruitmentRules(scope,now);if(rules==null)throw missing();
        esports.checkCategory(rules.categoryCode());
        var published=publicTeams.detail(team,scope,rules,now);
        if(published==null || published.recruitmentVersion!=expectedVersion)throw missing();
        var position=submissions.positions(published.submissionId).stream().filter(p->p.code().equals(code)).findFirst().orElseThrow(CaptainRecommendationAccess::missing);
        if(facts.livePosition(team,position.positionId())!=1 || facts.positionMembers(team,position.positionId())>=position.targetCount())throw missing();
        return new Context(team,scope,published.submissionId,published.recruitmentVersion,position.positionId(),code,rules.categoryCode(),now);
    }
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"MATCH_UNAVAILABLE","未找到当前队长可操作且有空缺的已审岗位");}
}
