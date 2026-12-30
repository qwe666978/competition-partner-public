package com.competitionpartner.modules.team.service;

import com.competitionpartner.modules.team.dto.*;
import com.competitionpartner.modules.team.mapper.RecruitmentMapper;
import com.competitionpartner.modules.team.mapper.TeamMatchingTagsMapper;
import com.competitionpartner.modules.team.mapper.TeamScheduleMapper;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecruitmentPreviewService {
    @Schema(name = "RecruitmentDraftPreview")
    public record Preview(TeamDtos.Detail team, String cooperationMode, String cityText,
            String captainPositionCode, List<String> omittedPositionCodes,
            List<RecruitmentSubmissionDtos.Position> positions, TeamMatchingDtos.Tags matching,
            TeamScheduleDtos.Schedule schedule, TeamSportDtos.Rule sportRequirement,
            TeamSportVenueDtos.Rule sportVenueRequirement, TeamGameDtos.Rule gameRequirement,
            TeamGamePlatformDtos.Rule gamePlatformRequirement, TeamGameRegionDtos.Rule gameRegionRequirement) {}

    private final TeamService teams;
    private final RecruitmentMapper drafts;
    private final RecruitmentPreviewPositions positions;
    private final TeamMatchingTagsMapper tags;
    private final TeamScheduleMapper schedules;
    private final TeamSportRules sports;
    private final TeamSportVenueRules venues;
    private final TeamGameRules games;
    private final TeamGamePlatformRules platforms;
    private final TeamGameRegionRules regions;

    public RecruitmentPreviewService(TeamService teams, RecruitmentMapper drafts,
            RecruitmentPreviewPositions positions, TeamMatchingTagsMapper tags, TeamScheduleMapper schedules,
            TeamSportRules sports, TeamSportVenueRules venues, TeamGameRules games,
            TeamGamePlatformRules platforms, TeamGameRegionRules regions) {
        this.teams = teams;
        this.drafts = drafts;
        this.positions = positions;
        this.tags = tags;
        this.schedules = schedules;
        this.sports = sports;
        this.venues = venues;
        this.games = games;
        this.platforms = platforms;
        this.regions = regions;
    }

    /** 先验证当前队长，再在同一个读快照内拼装。预览没有提交编号，也不产生资格确认或待审记录。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Preview read(long actor, long id) {
        var team = teams.detail(actor, id);
        var settings = drafts.settings(id);
        boolean sport = "SPORTS".equals(team.categoryCode());
        boolean game = "ESPORTS".equals(team.categoryCode());
        return new Preview(team, settings == null ? null : settings.cooperationMode(),
                settings == null ? null : settings.cityText(),
                settings == null ? null : settings.captainPositionCode(),
                drafts.omittedPositions(id).stream().map(RecruitmentMapper.PositionRow::code).toList(),
                positions.read(id, team.categoryCode(), drafts.positions(id)),
                new TeamMatchingDtos.Tags(tags.draft(id, "GOAL"), tags.draft(id, "COOPERATION")),
                new TeamScheduleDtos.Schedule(schedules.draftZone(id), schedules.draftSlots(id)),
                sport ? sports.draft(id) : null, sport ? venues.draft(id) : null,
                game ? games.draft(id) : null, game ? platforms.draft(id) : null,
                game ? regions.draft(id) : null);
    }
}
