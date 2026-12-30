package com.competitionpartner.modules.team.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class TeamSourceMigrationDtos {
    private TeamSourceMigrationDtos(){}
    @Schema(name="TeamSourceMigrationRequest")
    public record Migrate(@NotNull @Positive Long expectedVersion,
        @NotNull @Positive Long expectedBoundRevisionId,
        @NotNull @Positive Long targetCompetitionRevisionId,
        @NotBlank @Size(max=800) String reason,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean eligibilityAcknowledged) {}
    @Schema(name="TeamSourceMigrationReceipt")
    public record Receipt(String migrationId,String teamId,long version,String previousRevisionId,
        String competitionRevisionId,boolean reviewRequired) {}
}
