package com.competitionpartner.modules.resume.dto;

import java.time.*;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ExperienceAwardDtos {
    private ExperienceAwardDtos() {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceAwardAdd")
    public record Add(
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String name,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String levelText,
        @JsonDeserialize(using=StrictExperienceDateDeserializer.class) LocalDate awardedOn) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceAwardUpdate")
    public record Update(
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String name,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String levelText,
        @JsonDeserialize(using=StrictExperienceDateDeserializer.class) LocalDate awardedOn) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceAwardRemove")
    public record Remove(@JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceAwardItem")
    public record Award(String awardId,String name,String levelText,LocalDate awardedOn,String sourceType,Instant createdAt) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceAwardView")
    public record View(String experienceId,long version,List<Award> awards) {}
}
