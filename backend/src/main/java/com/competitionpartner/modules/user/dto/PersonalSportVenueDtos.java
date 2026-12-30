package com.competitionpartner.modules.user.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PersonalSportVenueDtos {
    private PersonalSportVenueDtos() {}

    @Schema(name="PersonalSportVenueMode", enumAsRef=true, description="UNKNOWN未填写；NONE明确本城市暂无可达场地；SELECTED自述选择，不代表常住地或交通保证")
    public enum Mode {
        UNKNOWN, NONE, SELECTED;
        @JsonCreator public static Mode parse(JsonNode node) {
            if (!node.isString()) throw new IllegalArgumentException("场地意愿模式须为字符串");
            return valueOf(node.asText());
        }
    }
    @Schema(name="PersonalSportVenueUpdate")
    public record Update(
            @NotNull @PositiveOrZero @JsonDeserialize(using=PersonalLocationDtos.VersionValue.class) Long expectedVersion,
            @NotNull Mode mode,
            @NotNull @Size(max=5)
            @JsonDeserialize(contentUsing=com.competitionpartner.modules.team.dto.PositionLocationDtos.IdValue.class)
            List<@NotNull String> venueIds) {}

    @Schema(name="PersonalSportVenueItem")
    public record Venue(String id, String code, String name, boolean enabled) {}

    @Schema(name="PersonalSportVenueCity")
    public record City(String id,String regionName,String cityName,boolean enabled) {}
    @Schema(name="PersonalSportVenuePreference")
    public record Preference(long version, Mode mode, City city, List<Venue> venues) {}
    @Schema(name="PersonalSportVenuePage")
    public record Page(List<Preference> items, int page, int size, long total) {}
}
