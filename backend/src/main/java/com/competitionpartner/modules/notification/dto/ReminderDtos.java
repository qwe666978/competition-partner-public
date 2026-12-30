package com.competitionpartner.modules.notification.dto;

import com.competitionpartner.modules.user.dto.PersonalLocationDtos.BooleanValue;
import com.competitionpartner.modules.user.dto.PersonalLocationDtos.VersionValue;
import jakarta.validation.constraints.*;
import java.time.Instant;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ReminderDtos {
    private ReminderDtos(){}
    public record Change(
        @NotNull @PositiveOrZero @JsonDeserialize(using=VersionValue.class) Long expectedVersion,
        @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean deadline,
        @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean matching,
        @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean review,
        @NotNull @AssertTrue @JsonDeserialize(using=BooleanValue.class) Boolean confirmed){}
    public record Check(@NotNull @PositiveOrZero @JsonDeserialize(using=VersionValue.class) Long expectedVersion){}
    public record Settings(boolean deadline,boolean matching,boolean review,long version,Instant lastCheckedAt,
                           Instant nextCheckAt,boolean due){}
    public record Result(Settings settings,int created,boolean matchingIncomplete){}
}
