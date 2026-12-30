package com.competitionpartner.modules.user.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

/** All collections are required: an empty array explicitly clears that section. */
public record MatchingProfileUpdate(
    @NotNull @PositiveOrZero Long expectedVersion,
    @NotBlank @Size(max=64) String timeZone,
    @Size(max=16) String cooperationMode,
    @NotNull @Size(max=4) List<@NotBlank @Size(max=32) String> goals,
    @NotNull @Size(max=4) List<@NotBlank @Size(max=32) String> cooperationPreferences,
    @NotNull @Size(max=30) List<@NotNull @Valid SkillInput> skills,
    @NotNull @Size(max=28) List<@NotNull @Valid AvailabilitySlot> availability) {

    public record SkillInput(
        @NotBlank @Pattern(regexp="[1-9][0-9]{0,17}") String skillId,
        @NotNull @Min(1) @Max(5) Integer level) {}

    public record AvailabilitySlot(
        @NotNull @Min(1) @Max(7) Integer weekday,
        @NotNull @Min(0) @Max(1439) Integer startMinute,
        @NotNull @Min(1) @Max(1440) Integer endMinute,
        @Pattern(regexp="[0-9]{4}-[0-9]{2}-[0-9]{2}") String validFrom,
        @Pattern(regexp="[0-9]{4}-[0-9]{2}-[0-9]{2}") String validTo) {}
}
