package com.competitionpartner.modules.team.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;

public final class TeamMatchingDtos {
    private TeamMatchingDtos() {}
    @Schema(name="TeamMatchingTags")
    public record Tags(List<String> goals,List<String> cooperationPreferences) {
        public Tags {goals=List.copyOf(goals);cooperationPreferences=List.copyOf(cooperationPreferences);}
    }
    @Schema(name="TeamMatchingDraft")
    public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,Tags matching) {}
    @Schema(name="TeamMatchingDraftUpdate")
    public record Update(@NotNull @Positive Long expectedVersion,
                         @NotNull @Size(max=4) List<@NotBlank @Size(max=32) String> goals,
                         @NotNull @Size(max=4) List<@NotBlank @Size(max=32) String> cooperationPreferences) {}
}
