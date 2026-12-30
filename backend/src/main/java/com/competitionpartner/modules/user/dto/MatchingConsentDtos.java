package com.competitionpartner.modules.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;

public final class MatchingConsentDtos {
    private MatchingConsentDtos() {}
    public enum Field { SKILLS, COMMON_TIME, GOALS, PREFERENCES }
    @Schema(name="MatchingConsentUpdate")
    public record Update(@NotNull @PositiveOrZero Long expectedVersion,
                         @NotNull @Size(max=4) List<@NotNull Field> useFields,
                         @NotNull @Size(max=4) List<@NotNull Field> displayFields) {}
    @Schema(name="MatchingConsent")
    public record Consent(@Schema(accessMode=Schema.AccessMode.READ_ONLY) long version,
                          List<Field> useFields,List<Field> displayFields) {
        public Consent {useFields=List.copyOf(useFields);displayFields=List.copyOf(displayFields);}
    }
}
