package com.competitionpartner.modules.team.service;

import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.team.mapper.RecruitmentSubmissionMapper;
import java.time.Clock;
import java.time.Instant;
import com.competitionpartner.modules.team.dto.TeamDtos.Detail;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Read-only readiness, not a migration or an official eligibility verification. */
@Service
public class TeamSourceMigrationPreviewService {
    @io.swagger.v3.oas.annotations.media.Schema(name="TeamSourceMigrationPreview")
    public record Preview(String teamId,long teamVersion,String boundRevisionId,
        TeamCompetitionAccess.MigrationSource latestPublicSource,int memberCount,
        boolean automaticChecksPassed,List<String> blockers,List<String> draftAdjustments) {}
    private final TeamService teams;
    private final TeamCompetitionAccess competitions;
    private final RecruitmentSubmissionMapper submissions;
    private final Clock clock;
    public TeamSourceMigrationPreviewService(TeamService teams,TeamCompetitionAccess competitions,
        RecruitmentSubmissionMapper submissions,Clock clock) {
        this.teams=teams;this.competitions=competitions;this.submissions=submissions;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Preview read(long actor,long id) {
        var team=teams.detail(actor,id);
        var source=competitions.migrationSource(Long.parseLong(team.scopeId()));
        return evaluate(team,source,submissions.pending(id)!=null,clock.instant());
    }
    /** The write transaction repeats these checks while holding scope/user/team locks. */
    static Preview evaluate(Detail team,TeamCompetitionAccess.MigrationSource source,boolean pending,Instant now) {
        var blockers=new ArrayList<String>();var adjustments=new ArrayList<String>();
        if(!"ACTIVE".equals(team.lifecycle()))blockers.add("TEAM_INACTIVE");
        if(pending)blockers.add("PENDING_RECRUITMENT_REVIEW");
        if(source==null)blockers.add("SOURCE_NOT_PUBLIC");
        else {
            if(source.revisionId().equals(team.competitionRevisionId()))blockers.add("SOURCE_UNCHANGED");
            if(!"TEAM".equals(source.entryMode()))blockers.add("ENTRY_MODE_NOT_TEAM");
            if(source.minMembers()==null || source.maxMembers()==null)blockers.add("TEAM_LIMITS_UNKNOWN");
            else {
                if(team.memberCount()>source.maxMembers())blockers.add("MEMBERS_EXCEED_LIMIT");
                if(team.capacity()<source.minMembers() || team.capacity()>source.maxMembers())adjustments.add("CAPACITY_ADJUSTMENT_REQUIRED");
            }
            if(source.registrationClosesAt()==null)blockers.add("REGISTRATION_DEADLINE_UNKNOWN");
            else {
                if(!now.isBefore(source.registrationClosesAt()))blockers.add("REGISTRATION_CLOSED");
                if(!team.recruitmentDeadline().isAfter(now) || team.recruitmentDeadline().isAfter(source.registrationClosesAt()))adjustments.add("DEADLINE_ADJUSTMENT_REQUIRED");
            }
            if("SUSPENDED".equals(source.registrationSuspension()))blockers.add("REGISTRATION_SUSPENDED");
            if("ENDED".equals(source.eventProgress()) || "CANCELLED".equals(source.eventProgress()))blockers.add("EVENT_UNAVAILABLE");
        }
        return new Preview(team.id(),team.version(),team.competitionRevisionId(),source,team.memberCount(),
            blockers.isEmpty(),List.copyOf(blockers),List.copyOf(adjustments));
    }
}
