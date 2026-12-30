package com.competitionpartner.modules.team.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public final class TeamScheduleDtos {
    private TeamScheduleDtos() {}

    @Schema(name="TeamScheduleSlot")
    public record Slot(
        @NotNull @Min(1) @Max(7) Integer weekday,
        @NotNull @Min(0) @Max(1439) Integer startMinute,
        @NotNull @Min(1) @Max(1440) Integer endMinute,
        @Pattern(regexp="[0-9]{4}-[0-9]{2}-[0-9]{2}") String validFrom,
        @Pattern(regexp="[0-9]{4}-[0-9]{2}-[0-9]{2}") String validTo) {}

    @Schema(name="TeamSchedule")
    public record Schedule(@Schema(nullable=true) String timeZone, List<Slot> availability) {
        public Schedule { availability=List.copyOf(availability); }
    }

    @Schema(name="TeamScheduleDraft")
    public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,Schedule schedule) {}

    @Schema(name="TeamScheduleDraftUpdate")
    public record Update(@NotNull @Positive Long expectedVersion,
                         @NotBlank @Size(max=64) String timeZone,
                         @NotNull @Size(max=28) List<@NotNull @Valid Slot> availability) {}
}
