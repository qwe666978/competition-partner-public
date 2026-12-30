package com.competitionpartner.modules.team.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class TeamSportVenueDtos {
    private TeamSportVenueDtos() {}
    @Schema(name="TeamSportVenueMode") public enum Mode { UNKNOWN, SELECTED;
        @JsonCreator public static Mode parse(JsonNode value) {
            if(!value.isString())throw new IllegalArgumentException("场地模式须为字符串");
            return valueOf(value.asText());
        }
    }
    @Schema(name="TeamSportVenueUpdate") public record Update(
        @NotNull @Positive @JsonDeserialize(using=com.competitionpartner.modules.user.dto.PersonalLocationDtos.VersionValue.class) Long expectedVersion,
        @NotNull Mode mode,
        @JsonDeserialize(using=PositionLocationDtos.IdValue.class) String cityId,
        @NotNull @Size(max=5) @JsonDeserialize(contentUsing=PositionLocationDtos.IdValue.class) List<@NotNull String> venueIds) {}
    @Schema(name="TeamSportVenueCity") public record City(String id,String regionName,String cityName,boolean enabled) {}
    @Schema(name="TeamSportVenueItem") public record Venue(String id,String code,String name,boolean enabled) {}
    @Schema(name="TeamSportVenueRule") public record Rule(Mode mode,City city,List<Venue> venues) {
        public Rule { venues=List.copyOf(venues); }
    }
    @Schema(name="TeamSportVenueDraft") public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,Rule sportVenueRequirement) {}
}
