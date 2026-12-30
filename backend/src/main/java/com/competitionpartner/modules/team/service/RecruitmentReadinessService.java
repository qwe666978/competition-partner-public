package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.team.dto.RecruitmentReviewDtos.Readiness;
import com.competitionpartner.modules.team.mapper.RecruitmentMapper;
import com.competitionpartner.modules.team.mapper.RecruitmentReviewMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** A short-lived automated check, never an approval or official eligibility verification. */
@Service
public class RecruitmentReadinessService {
    private final RecruitmentReviewService access;
    private final RecruitmentSubmissionService submissions;
    private final TeamCompetitionAccess competitions;
    private final RecruitmentMapper drafts;
    private final Clock clock;
    private final RecruitmentReviewMapper reviews;
    private final PositionLocationRules locationRules;private final TeamSportRules sportRules;private final TeamGameRules gameRules;private final TeamGamePlatformRules platformRules;private final TeamGameRegionRules regionRules;
    private final EsportsJobRules esportsJobs;

    public RecruitmentReadinessService(RecruitmentReviewService access,RecruitmentSubmissionService submissions,
            TeamCompetitionAccess competitions,RecruitmentMapper drafts,Clock clock,RecruitmentReviewMapper reviews,PositionLocationRules locationRules,TeamSportRules sportRules,TeamGameRules gameRules,TeamGamePlatformRules platformRules,TeamGameRegionRules regionRules,EsportsJobRules esportsJobs) {
        this.esportsJobs=esportsJobs;
        this.access=access;this.submissions=submissions;this.competitions=competitions;
        this.drafts=drafts;this.clock=clock;
        this.regionRules=regionRules;this.platformRules=platformRules;this.gameRules=gameRules;this.sportRules=sportRules;this.locationRules=locationRules;this.reviews=reviews;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Readiness inspect(long actor,long id) {
        var context=access.lockForReview(actor,id);
        var row=context.submission();var team=context.team();
        if(!Objects.equals(row.claimedBy,actor) || !"PENDING".equals(row.state) || !"ACTIVE".equals(team.lifecycle))
            throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可检查的招募任务");
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var issues=new ArrayList<String>();
        var source=competitions.inspectCreation(row.scopeId,row.competitionRevisionId,now);
        var rules=source.rules();
        if(source.problem()!=null)issues.add(source.problem());
        if(row.submittedVersion!=team.version) issues.add("TEAM_VERSION_CHANGED");
        if(reviews.activeCount(row.teamId)<1 || reviews.activeCount(row.teamId)>row.capacity || reviews.activeCaptain(row.teamId,team.captainId)!=1 || reviews.snapshotMemberProblems(row.teamId,row.id)!=0)
            issues.add("TEAM_MEMBERSHIP_UNSUPPORTED");
        if(!row.recruitmentDeadline.isAfter(now)) issues.add("RECRUITMENT_EXPIRED");
        if(rules!=null) {
            if(row.capacity<rules.minimum() || row.capacity>rules.maximum()) issues.add("CAPACITY_OUTSIDE_RULES");
            if(row.recruitmentDeadline.isAfter(rules.closesAt())) issues.add("DEADLINE_AFTER_REGISTRATION");
        }
        var snapshot=submissions.snapshot(row);
        if(!locationRules.snapshotAvailable(snapshot,rules==null?null:rules.categoryCode()))issues.add("LOCATION_CITY_UNAVAILABLE");
        if(!sportRules.available(row.id,rules==null?null:rules.categoryCode()))issues.add("SPORT_UNAVAILABLE");
        if(!sportRules.positionsAvailable(row.id,rules==null?null:rules.categoryCode()))issues.add("SPORT_POSITION_UNAVAILABLE");
        if(!sportRules.levelsAvailable(row.id,rules==null?null:rules.categoryCode()))issues.add("SPORT_LEVEL_UNAVAILABLE");
        if(!sportRules.venuesAvailable(row.id,rules==null?null:rules.categoryCode()))issues.add("SPORT_VENUE_UNAVAILABLE");
        if(!gameRules.available(row.id,rules==null?null:rules.categoryCode()))issues.add("GAME_UNAVAILABLE");
        if(!platformRules.available(row.id,rules==null?null:rules.categoryCode()))issues.add("GAME_PLATFORM_UNAVAILABLE");
        if(!regionRules.available(row.id,rules==null?null:rules.categoryCode()))issues.add("GAME_REGION_UNAVAILABLE");
        if(rules!=null && "ESPORTS".equals(rules.categoryCode()) && !esportsJobs.available(row.id)) issues.add("ESPORTS_REQUIREMENT_UNAVAILABLE");
        long total=snapshot.positions().stream().mapToLong(p->p.targetCount()).sum();
        if(snapshot.positions().isEmpty() || total!=row.capacity || snapshot.positions().stream().noneMatch(p->p.code().equals(row.captainPositionCode)))
            issues.add("POSITIONS_INCOMPLETE");
        var skillIds=snapshot.positions().stream().flatMap(p->p.skills().stream()).map(s->Long.parseLong(s.skillId())).collect(java.util.stream.Collectors.toSet());
        if(!skillIds.isEmpty() && reviews.enabledSkills(skillIds)!=skillIds.size())
            issues.add("SKILL_UNAVAILABLE");
        return new Readiness(Long.toString(id),row.reviewVersion,team.version,now,issues.isEmpty(),true,java.util.List.copyOf(issues));
    }
}
