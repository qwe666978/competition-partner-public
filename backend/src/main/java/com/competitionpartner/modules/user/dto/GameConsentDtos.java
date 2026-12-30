package com.competitionpartner.modules.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class GameConsentDtos {
    private GameConsentDtos() {}

    @Schema(name="GameMatchingConsentUpdate")
    public record Update(
        @NotNull @PositiveOrZero @JsonDeserialize(using=PersonalLocationDtos.VersionValue.class) Long expectedVersion,
        @NotNull @JsonDeserialize(using=PersonalLocationDtos.BooleanValue.class) Boolean useForMatching) {}

    @Schema(name="GameMatchingConsent")
    public record Consent(long version, boolean useForMatching) {}
}
