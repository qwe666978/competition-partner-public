package com.competitionpartner.modules.review.dto;

import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import com.competitionpartner.modules.resume.dto.ExperienceDtos;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ReviewSummaryDtos {
    private ReviewSummaryDtos(){}
    public record Consent(
        @NotNull @PositiveOrZero @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @NotNull @PositiveOrZero @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedSourceVersion,
        @NotNull @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean enabled,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed) {}
    public record Setting(long version,long sourceVersion,boolean enabled,boolean available) {}
    public record Mean(String dimension,BigDecimal average) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Summary(String state,Long reviewers,Long teams,Long samples,List<Mean> means) {
        public static Summary insufficient(){return new Summary("INSUFFICIENT",null,null,null,null);}
    }
}
