package com.competitionpartner.modules.team.service;

import com.competitionpartner.modules.team.dto.PositionTimeDtos;
import com.competitionpartner.modules.team.dto.RecruitmentSubmissionDtos.Position;
import com.competitionpartner.modules.team.mapper.*;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 只供队长工作稿预览使用。以岗位主键关联各组要求，不能按列表下标拼接。 */
@Component
final class RecruitmentPreviewPositions {
    private final RecruitmentSubmissionMapper submissions;
    private final PositionTimeMapper times;
    private final PositionCooperationMapper cooperation;
    private final PositionExperienceMapper experience;
    private final PositionLocationRules locations;
    private final PositionSportRules sports;
    private final PositionSportLevelRules levels;
    private final EsportsJobRules games;

    RecruitmentPreviewPositions(RecruitmentSubmissionMapper submissions, PositionTimeMapper times,
            PositionCooperationMapper cooperation, PositionExperienceMapper experience,
            PositionLocationRules locations, PositionSportRules sports,
            PositionSportLevelRules levels, EsportsJobRules games) {
        this.submissions = submissions;
        this.times = times;
        this.cooperation = cooperation;
        this.experience = experience;
        this.locations = locations;
        this.sports = sports;
        this.levels = levels;
        this.games = games;
    }

    List<Position> read(long team, String category, List<RecruitmentMapper.PositionRow> rows) {
        var byTime = times.positions(team).stream().collect(Collectors.toMap(
                PositionTimeMapper.PositionRow::positionId, Function.identity()));
        var byMode = cooperation.positions(team).stream().collect(Collectors.toMap(
                PositionCooperationMapper.PositionRow::positionId, Function.identity()));
        var byExperience = experience.positions(team).stream().collect(Collectors.toMap(
                PositionExperienceMapper.PositionRow::positionId, Function.identity()));
        boolean sport = "SPORTS".equals(category);
        return rows.stream().map(p -> {
            long id = p.id();
            var time = Objects.requireNonNull(byTime.get(id));
            var location = locations.draft(new PositionLocationMapper.PositionRow(id, p.code(), p.title()));
            return new Position(Long.toString(id), p.code(), p.title(), p.targetCount(), p.requirementsText(),
                    submissions.previewSkills(id),
                    new PositionTimeDtos.Rule(time.syncMode(), time.weeklyHours(), time.hardMinimum()),
                    byMode.get(id).cooperationRequirement(), location.locationRequirement(),
                    byExperience.get(id).experienceRequirement(),
                    sport ? sports.draft(id) : null, sport ? levels.draft(id) : null,
                    "ESPORTS".equals(category) ? games.draft(id) : null);
        }).toList();
    }
}
